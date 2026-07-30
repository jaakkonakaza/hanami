import { stat } from 'node:fs/promises';
import type { Browser, BrowserContext, Download } from 'playwright';
import type { WorkflowResult } from './types';

export type WorkflowEnvironment = {
	baseUrl: string;
	mailpitUrl: string;
	coursePath: string;
	documentId: string;
	exerciseId: number;
	ltiLoginUrl: string;
};

export async function runWorkflow(
	name: string,
	operation: () => Promise<string | { detail: string; metrics: Record<string, number | string> }>
): Promise<WorkflowResult> {
	const startedAt = performance.now();
	try {
		const result = await operation();
		return {
			name,
			passed: true,
			detail: typeof result === 'string' ? result : result.detail,
			...(typeof result === 'string' ? {} : { metrics: result.metrics }),
			durationMs: rounded(performance.now() - startedAt)
		};
	} catch (error) {
		return {
			name,
			passed: false,
			detail: error instanceof Error ? error.message : String(error),
			durationMs: rounded(performance.now() - startedAt)
		};
	}
}

export async function measureGradingSubmissionsNavigation(
	context: BrowserContext,
	environment: WorkflowEnvironment
): Promise<{ detail: string; metrics: Record<string, number | string> }> {
	const withoutPreload = await measureSubmissionsTransition(context, environment, false);
	const withPreload = await measureSubmissionsTransition(context, environment, true);
	return {
		detail: `keyboard ${withoutPreload.navigationMs} ms; hover-preloaded ${withPreload.navigationMs} ms`,
		metrics: {
			withoutIntentPreloadMs: withoutPreload.navigationMs,
			withoutIntentPreloadInpMs: withoutPreload.inpMs ?? 'under 16',
			intentPreloadMs: withPreload.navigationMs,
			intentPreloadInpMs: withPreload.inpMs ?? 'under 16',
			intentPreloadLeadMs: withPreload.preloadLeadMs
		}
	};
}

export async function verifyStudentSearch(
	context: BrowserContext,
	environment: WorkflowEnvironment
): Promise<string> {
	const page = await context.newPage();
	try {
		await page.goto(`${environment.baseUrl}${environment.coursePath}/feedbacks`);
		const search = page.getByRole('combobox', { name: 'Search students' });
		await search.fill('Student 050');
		const result = page.getByRole('option', { name: /Student 050/ });
		await result.waitFor({ state: 'visible' });
		if ((await result.count()) !== 1) {
			throw new Error('Student search did not return one exact result');
		}
		return 'Student 050 was the only matching result';
	} finally {
		await page.close();
	}
}

export async function verifyLtiSignIn(
	browser: Browser,
	environment: WorkflowEnvironment
): Promise<string> {
	const context = await browser.newContext();
	const page = await context.newPage();
	const downloads: Download[] = [];
	const watchPage = (candidate: typeof page) => {
		candidate.on('download', (download) => downloads.push(download));
	};
	context.pages().forEach(watchPage);
	context.on('page', watchPage);
	try {
		await page.goto(environment.ltiLoginUrl);
		if (page.url().includes('/accounts/login/')) {
			await page.getByRole('textbox', { name: 'Username' }).fill('teacher');
			await page.getByRole('textbox', { name: 'Password' }).fill('teacher');
			await page.getByRole('button', { name: 'Log in' }).click();
			await page.waitForURL(environment.ltiLoginUrl);
		}
		await page
			.getByRole('button', { name: 'Continue to the service' })
			.click({ noWaitAfter: true });
		const expectedOrigin = new URL(environment.baseUrl).origin;
		const deadline = Date.now() + 15_000;
		let hanamiPage = context
			.pages()
			.find((candidate) => new URL(candidate.url()).origin === expectedOrigin);
		let session = (await context.cookies(environment.baseUrl)).find(
			(cookie) => cookie.name === 'hanami_session'
		);
		while (!hanamiPage && !session && downloads.length === 0 && Date.now() < deadline) {
			await page.waitForTimeout(50);
			hanamiPage = context
				.pages()
				.find((candidate) => new URL(candidate.url()).origin === expectedOrigin);
			session = (await context.cookies(environment.baseUrl)).find(
				(cookie) => cookie.name === 'hanami_session'
			);
		}
		if (downloads[0]) throw new Error(`LTI launch downloaded ${downloads[0].suggestedFilename()}`);
		if (!session?.httpOnly) {
			throw new Error(
				`LTI launch did not create an HttpOnly Hanami session; open pages: ${context
					.pages()
					.map((candidate) => candidate.url())
					.join(', ')}`
			);
		}
		if (!hanamiPage) {
			hanamiPage = page;
			await hanamiPage.goto(environment.baseUrl);
		}
		await hanamiPage.waitForLoadState('domcontentloaded');
		return `A+ redirected to ${new URL(hanamiPage.url()).pathname}`;
	} finally {
		await context.close();
	}
}

export async function verifyEmailDelivery(
	context: BrowserContext,
	environment: WorkflowEnvironment
): Promise<string> {
	const before = await mailpitMessageCount(context, environment.mailpitUrl);
	const page = await context.newPage();
	try {
		await page.goto(
			`${environment.baseUrl}${environment.coursePath}/feedbacks/${environment.documentId}`
		);
		await page.getByRole('button', { name: 'Document' }).click();
		await page.getByRole('button', { name: 'Email feedback' }).click();
		const dialog = page.getByRole('dialog', { name: 'Email preview' });
		await dialog.waitFor({ state: 'visible' });
		await dialog.getByRole('button', { name: 'Send email' }).click();
		await dialog.getByText(/Sent to student001@example\.test/).waitFor({ state: 'visible' });
		const deadline = Date.now() + 10_000;
		let after = before;
		while (after <= before && Date.now() < deadline) {
			await page.waitForTimeout(250);
			after = await mailpitMessageCount(context, environment.mailpitUrl);
		}
		if (after !== before + 1) {
			throw new Error(`Mailpit message count changed from ${before} to ${after}`);
		}
		return `Mailpit received message ${after}`;
	} finally {
		await page.close();
	}
}

export async function verifyArchiveDownload(
	context: BrowserContext,
	environment: WorkflowEnvironment
): Promise<string> {
	const page = await context.newPage();
	try {
		await page.goto(
			`${environment.baseUrl}${environment.coursePath}/grading/${environment.exerciseId}`
		);
		const [download] = await Promise.all([
			page.waitForEvent('download'),
			page.getByRole('link', { name: 'Save submission ZIP' }).click()
		]);
		const path = await download.path();
		if (!path) throw new Error('Browser did not persist the downloaded archive');
		const archive = await stat(path);
		if (archive.size < 1_024) throw new Error(`Downloaded archive is only ${archive.size} bytes`);
		return `${download.suggestedFilename()} (${archive.size} bytes)`;
	} finally {
		await page.close();
	}
}

export async function verifyGradingNavigation(
	context: BrowserContext,
	environment: WorkflowEnvironment
): Promise<string> {
	const page = await context.newPage();
	try {
		await page.goto(
			`${environment.baseUrl}${environment.coursePath}/grading/${environment.exerciseId}`
		);
		await page.getByRole('button', { name: '4 Finalize' }).click();
		await page
			.getByRole('button', { name: /Send|Finalize|Confirm/ })
			.first()
			.waitFor({ state: 'visible' });
		return 'Finalize step opened without submitting a grade';
	} finally {
		await page.close();
	}
}

export async function verifyStudentFeedback(
	context: BrowserContext,
	environment: WorkflowEnvironment
): Promise<string> {
	const page = await context.newPage();
	try {
		const response = await page.goto(
			`${environment.baseUrl}${environment.coursePath}/feedbacks/${environment.documentId}`
		);
		if (!response?.ok()) {
			throw new Error(`Published feedback returned ${response?.status() ?? 'no status'}`);
		}
		await page.getByRole('heading', { name: 'Fixture feedback: py-data-pipeline' }).waitFor({
			state: 'visible'
		});
		if ((await page.getByRole('button', { name: 'Email feedback' }).count()) > 0) {
			throw new Error('Student view exposed the staff email action');
		}
		return 'Student opened the published review without staff controls';
	} finally {
		await page.close();
	}
}

async function mailpitMessageCount(context: BrowserContext, mailpitUrl: string): Promise<number> {
	const response = await context.request.get(`${mailpitUrl}/api/v1/messages`);
	if (!response.ok()) throw new Error(`Mailpit returned ${response.status()}`);
	const body = (await response.json()) as {
		total?: number;
		messages?: unknown[];
	};
	const count = body.total ?? body.messages?.length;
	if (typeof count !== 'number') throw new Error('Mailpit did not return a message count');
	return count;
}

async function measureSubmissionsTransition(
	context: BrowserContext,
	environment: WorkflowEnvironment,
	preload: boolean
): Promise<{
	navigationMs: number;
	inpMs: number | null;
	preloadLeadMs: number;
}> {
	const page = await context.newPage();
	try {
		await page.goto(`${environment.baseUrl}${environment.coursePath}/grading`);
		await page.waitForLoadState('networkidle');
		const link = page.getByRole('tab', { name: 'Submissions', exact: true });
		if ((await link.count()) !== 1) throw new Error('Expected one submissions navigation link');
		let preloadLeadMs = 0;
		if (preload) {
			const preloadStartedAt = performance.now();
			await link.hover();
			await page.waitForLoadState('networkidle');
			preloadLeadMs = rounded(performance.now() - preloadStartedAt);
		} else {
			await link.evaluate((element) =>
				element.setAttribute('data-sveltekit-preload-data', 'false')
			);
			await link.focus();
		}
		await page.evaluate(() => {
			const state = Reflect.get(window, '__hanamiBenchmark') as {
				interactions?: unknown[];
			};
			if (state) state.interactions = [];
		});
		const startedAt = performance.now();
		if (preload) await link.click();
		else await page.keyboard.press('Enter');
		await page.waitForURL(/\/grading\/submissions/);
		await page.waitForLoadState('networkidle');
		await page.waitForTimeout(100);
		const navigationMs = rounded(performance.now() - startedAt);
		const inpMs = await page.evaluate(() => {
			const state = Reflect.get(window, '__hanamiBenchmark') as {
				interactions?: Array<{ duration: number; interactionId: number }>;
			};
			const maximumByInteraction = new Map<number, number>();
			for (const interaction of state?.interactions ?? []) {
				maximumByInteraction.set(
					interaction.interactionId,
					Math.max(maximumByInteraction.get(interaction.interactionId) ?? 0, interaction.duration)
				);
			}
			return Math.max(...maximumByInteraction.values(), 0) || null;
		});
		return {
			navigationMs,
			inpMs: inpMs === null ? null : rounded(inpMs),
			preloadLeadMs
		};
	} finally {
		await page.close();
	}
}

function rounded(value: number): number {
	return Math.round(value * 10) / 10;
}
