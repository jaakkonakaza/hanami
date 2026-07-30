import type { Browser, BrowserContext, ConsoleMessage, Page } from 'playwright';
import type {
	Diagnostic,
	InteractionSample,
	LayoutShiftSample,
	NavigationMetrics,
	NetworkProfile,
	RouteDefinition,
	RouteResult
} from './types';

type BrowserEnvironment = {
	baseUrl: string;
	backendUrl: string;
	frontendServiceSecret: string;
	settleMs: number;
	viewport: { width: number; height: number };
	network: NetworkProfile | null;
};

const sessionIds = new WeakMap<BrowserContext, string>();

export async function createBenchmarkContext(
	browser: Browser,
	environment: Pick<BrowserEnvironment, 'viewport'>
): Promise<BrowserContext> {
	const context = await browser.newContext({ viewport: environment.viewport });
	await context.addInitScript(() => {
		const state = {
			layoutShifts: [] as LayoutShiftSample[],
			largestContentfulPaintMs: null as number | null,
			longTasks: [] as Array<{ duration: number }>,
			interactions: [] as InteractionSample[]
		};
		Reflect.set(window, '__hanamiBenchmark', state);
		try {
			new PerformanceObserver((list) => {
				for (const entry of list.getEntries()) {
					const shift = entry as PerformanceEntry & {
						hadRecentInput: boolean;
						value: number;
						sources?: Array<{ node?: Node }>;
					};
					if (!shift.hadRecentInput) {
						const elements = (shift.sources ?? [])
							.map((source) => layoutShiftElementLabel(source.node))
							.filter((label): label is string => label !== null);
						state.layoutShifts.push({
							startTime: shift.startTime,
							value: shift.value,
							elements
						});
					}
				}
			}).observe({ type: 'layout-shift', buffered: true });
		} catch {}
		try {
			new PerformanceObserver((list) => {
				const last = list.getEntries().at(-1);
				if (last) state.largestContentfulPaintMs = last.startTime;
			}).observe({ type: 'largest-contentful-paint', buffered: true });
		} catch {}
		try {
			new PerformanceObserver((list) => {
				for (const entry of list.getEntries()) state.longTasks.push({ duration: entry.duration });
			}).observe({ type: 'longtask', buffered: true });
		} catch {}
		try {
			new PerformanceObserver((list) => {
				for (const rawEntry of list.getEntries()) {
					const entry = rawEntry as PerformanceEventTiming;
					if (!entry.interactionId) continue;
					state.interactions.push({
						name: entry.name,
						duration: entry.duration,
						inputDelay: entry.processingStart - entry.startTime,
						processingDuration: entry.processingEnd - entry.processingStart,
						presentationDelay: entry.startTime + entry.duration - entry.processingEnd,
						interactionId: entry.interactionId,
						target: elementLabel(entry.target)
					});
				}
			}).observe({ type: 'event', buffered: true, durationThreshold: 16 });
		} catch {}

		function layoutShiftElementLabel(node: Node | undefined): string | null {
			return elementLabel(node);
		}

		function elementLabel(node: EventTarget | null | undefined): string | null {
			if (!(node instanceof Element)) return null;
			if (node.id) return `${node.tagName.toLowerCase()}#${node.id}`;
			const testId = node.getAttribute('data-testid');
			if (testId) return `${node.tagName.toLowerCase()}[data-testid="${testId}"]`;
			const role = node.getAttribute('role');
			const classes = [...node.classList].slice(0, 2).join('.');
			return `${node.tagName.toLowerCase()}${role ? `[role="${role}"]` : ''}${classes ? `.${classes}` : ''}`;
		}
	});
	return context;
}

export async function createAuthenticatedContext(
	browser: Browser,
	environment: BrowserEnvironment,
	token: string,
	role: string
): Promise<BrowserContext> {
	const context = await createBenchmarkContext(browser, environment);
	const response = await context.request.post(
		`${environment.backendUrl}/internal/frontend/sessions`,
		{
			data: { token },
			headers: {
				'X-Hanami-Frontend-Secret': environment.frontendServiceSecret,
				'X-Request-ID': `test-course-benchmark-${role}`
			}
		}
	);
	if (!response.ok()) throw new Error(`${role} session exchange returned ${response.status()}`);
	const session = (await response.json()) as {
		sessionId?: string;
		expiresAtMillis?: number;
	};
	if (!session.sessionId || !session.expiresAtMillis) {
		throw new Error(`${role} session exchange returned an invalid response`);
	}
	await context.addCookies([
		{
			name: 'hanami_session',
			value: session.sessionId,
			url: environment.baseUrl,
			httpOnly: true,
			sameSite: 'Lax',
			secure: environment.baseUrl.startsWith('https:'),
			expires: Math.floor(session.expiresAtMillis / 1_000)
		}
	]);
	sessionIds.set(context, session.sessionId);
	return context;
}

export async function revokeBenchmarkSession(
	context: BrowserContext,
	environment: Pick<BrowserEnvironment, 'backendUrl' | 'frontendServiceSecret'>
): Promise<void> {
	const sessionId = sessionIds.get(context);
	if (!sessionId) return;
	const response = await context.request.delete(
		`${environment.backendUrl}/internal/frontend/session`,
		{
			headers: {
				Authorization: `Bearer ${sessionId}`,
				'X-Hanami-Frontend-Secret': environment.frontendServiceSecret,
				'X-Request-ID': 'test-course-benchmark-revoke'
			}
		}
	);
	if (!response.ok()) throw new Error(`Benchmark session revocation returned ${response.status()}`);
	sessionIds.delete(context);
}

export async function benchmarkRoute(
	context: BrowserContext,
	route: RouteDefinition,
	environment: Pick<BrowserEnvironment, 'baseUrl' | 'settleMs'>
): Promise<RouteResult> {
	const page = await context.newPage();
	const diagnostics: Diagnostic[] = [];
	collectDiagnostics(page, diagnostics);
	const session = await context.newCDPSession(page);
	await session.send('Network.enable');
	if (environment.network) {
		await session.send('Network.emulateNetworkConditions', {
			offline: false,
			latency: environment.network.latencyMs,
			downloadThroughput: (environment.network.downloadKbps * 1024) / 8,
			uploadThroughput: (environment.network.uploadKbps * 1024) / 8,
			connectionType: 'cellular4g'
		});
	}
	await session.send('Network.setCacheDisabled', { cacheDisabled: true });
	const cold = await measureNavigation(page, route.path, environment);
	await session.send('Network.setCacheDisabled', { cacheDisabled: false });
	const warm = await measureNavigation(page, route.path, environment);
	await session.detach();
	await page.close();
	return { ...route, cold, warm, diagnostics };
}

function collectDiagnostics(page: Page, diagnostics: Diagnostic[]): void {
	page.on('console', (message: ConsoleMessage) => {
		if (message.type() !== 'warning' && message.type() !== 'error') return;
		if (
			message.location().url === 'about:srcdoc' &&
			message.text().startsWith("Blocked script execution in 'about:srcdoc'")
		) {
			return;
		}
		diagnostics.push({
			kind: 'console',
			level: message.type(),
			message: message.text(),
			url: message.location().url || undefined
		});
	});
	page.on('pageerror', (error) => {
		diagnostics.push({ kind: 'page-error', message: error.message });
	});
	page.on('requestfailed', (request) => {
		if (request.failure()?.errorText === 'net::ERR_ABORTED') return;
		diagnostics.push({
			kind: 'request-failed',
			message: request.failure()?.errorText ?? 'Request failed',
			url: request.url()
		});
	});
}

async function measureNavigation(
	page: Page,
	path: string,
	environment: Pick<BrowserEnvironment, 'baseUrl' | 'settleMs'>
): Promise<NavigationMetrics> {
	const startedAt = performance.now();
	const response = await page.goto(`${environment.baseUrl}${path}`, {
		waitUntil: 'commit'
	});
	await page.waitForFunction(
		() => {
			const shell = document.querySelector('[data-hanami-shell]');
			if (!shell) return false;
			return [...shell.querySelectorAll<HTMLElement>('*')].some((element) => {
				const style = getComputedStyle(element);
				const rect = element.getBoundingClientRect();
				return (
					style.visibility !== 'hidden' &&
					style.display !== 'none' &&
					rect.width > 0 &&
					rect.height > 0
				);
			});
		},
		undefined,
		{ timeout: 20_000 }
	);
	const shellVisibleMs = performance.now() - startedAt;
	let fullDataMs: number | null = null;
	try {
		await page.waitForFunction(
			() =>
				!document.querySelector(
					'[data-hanami-shell] [aria-busy="true"], [data-hanami-shell] [data-hanami-pending]'
				),
			undefined,
			{ timeout: 20_000 }
		);
		fullDataMs = performance.now() - startedAt;
	} catch {}
	let networkIdle = true;
	try {
		await page.waitForLoadState('networkidle', { timeout: 20_000 });
	} catch {
		networkIdle = false;
	}
	await page.waitForTimeout(environment.settleMs);
	await page.keyboard.press('Tab');
	await page.waitForTimeout(100);
	const wallMs = performance.now() - startedAt;
	const browserMetrics = await page.evaluate(() => {
		const navigation = performance.getEntriesByType('navigation')[0] as
			| PerformanceNavigationTiming
			| undefined;
		const resources = performance.getEntriesByType('resource') as PerformanceResourceTiming[];
		const state = Reflect.get(window, '__hanamiBenchmark') as {
			layoutShifts: LayoutShiftSample[];
			largestContentfulPaintMs: number | null;
			longTasks: Array<{ duration: number }>;
			interactions: InteractionSample[];
		};
		const firstContentfulPaint = performance.getEntriesByName('first-contentful-paint')[0];
		const inpInteraction = interactionToNextPaint(state?.interactions ?? []);
		return {
			ttfbMs: navigation?.responseStart ?? 0,
			domContentLoadedMs: navigation?.domContentLoadedEventEnd ?? 0,
			loadMs: navigation?.loadEventEnd ?? 0,
			firstContentfulPaintMs: firstContentfulPaint?.startTime ?? null,
			largestContentfulPaintMs: state?.largestContentfulPaintMs ?? null,
			inpInteraction,
			layoutShifts: state?.layoutShifts ?? [],
			transferBytes:
				(navigation?.transferSize ?? 0) +
				resources.reduce((total, resource) => total + resource.transferSize, 0),
			resourceCount: resources.length,
			longTaskCount: state?.longTasks.length ?? 0,
			longTaskDurationMs: state?.longTasks.reduce((total, entry) => total + entry.duration, 0) ?? 0,
			domElements: document.getElementsByTagName('*').length,
			documentHeight: document.documentElement.scrollHeight,
			title: document.title,
			bodyText: document.body.innerText
		};

		function interactionToNextPaint(interactions: InteractionSample[]): InteractionSample | null {
			const byInteraction = new Map<number, InteractionSample>();
			for (const interaction of interactions) {
				const current = byInteraction.get(interaction.interactionId);
				if (!current || interaction.duration > current.duration) {
					byInteraction.set(interaction.interactionId, interaction);
				}
			}
			const descending = [...byInteraction.values()].sort(
				(left, right) => right.duration - left.duration
			);
			return descending[Math.floor(descending.length / 50)] ?? null;
		}
	});
	if (!browserMetrics.bodyText.trim()) throw new Error(`${path} rendered an empty document`);
	const renderedErrorBoundary = await page
		.getByText('Something went wrong', { exact: true })
		.isVisible();
	return {
		wallMs: rounded(wallMs),
		shellVisibleMs: rounded(shellVisibleMs),
		fullDataMs: fullDataMs === null ? null : rounded(fullDataMs),
		status: response?.status() ?? null,
		finalUrl: page.url(),
		title: browserMetrics.title,
		ttfbMs: rounded(browserMetrics.ttfbMs),
		domContentLoadedMs: rounded(browserMetrics.domContentLoadedMs),
		loadMs: rounded(browserMetrics.loadMs),
		firstContentfulPaintMs: nullableRounded(browserMetrics.firstContentfulPaintMs),
		largestContentfulPaintMs: nullableRounded(browserMetrics.largestContentfulPaintMs),
		inpMs: nullableRounded(browserMetrics.inpInteraction?.duration ?? null),
		inpInteraction: browserMetrics.inpInteraction
			? roundInteraction(browserMetrics.inpInteraction)
			: null,
		cls: rounded(cumulativeLayoutShift(browserMetrics.layoutShifts), 4),
		layoutShifts: browserMetrics.layoutShifts
			.toSorted((left, right) => right.value - left.value)
			.slice(0, 5)
			.map((entry) => ({
				...entry,
				startTime: rounded(entry.startTime),
				value: rounded(entry.value, 4)
			})),
		transferBytes: browserMetrics.transferBytes,
		resourceCount: browserMetrics.resourceCount,
		longTaskCount: browserMetrics.longTaskCount,
		longTaskDurationMs: rounded(browserMetrics.longTaskDurationMs),
		domElements: browserMetrics.domElements,
		documentHeight: browserMetrics.documentHeight,
		networkIdle,
		renderedErrorBoundary
	};
}

function roundInteraction(interaction: InteractionSample): InteractionSample {
	return {
		...interaction,
		duration: rounded(interaction.duration),
		inputDelay: rounded(interaction.inputDelay),
		processingDuration: rounded(interaction.processingDuration),
		presentationDelay: rounded(interaction.presentationDelay)
	};
}

function cumulativeLayoutShift(entries: Array<{ startTime: number; value: number }>): number {
	let maximum = 0;
	let windowValue = 0;
	let windowStart = 0;
	let previous = 0;
	for (const entry of entries) {
		if (
			windowValue === 0 ||
			entry.startTime - previous > 1_000 ||
			entry.startTime - windowStart > 5_000
		) {
			windowStart = entry.startTime;
			windowValue = entry.value;
		} else {
			windowValue += entry.value;
		}
		previous = entry.startTime;
		maximum = Math.max(maximum, windowValue);
	}
	return maximum;
}

function nullableRounded(value: number | null): number | null {
	return value === null ? null : rounded(value);
}

function rounded(value: number, digits = 1): number {
	const scale = 10 ** digits;
	return Math.round(value * scale) / scale;
}
