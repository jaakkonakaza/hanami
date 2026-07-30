export type BrowserRole = 'anonymous' | 'teacher' | 'student';

export type RouteDefinition = {
	name: string;
	path: string;
	role: BrowserRole;
};

export type Diagnostic = {
	kind: 'console' | 'page-error' | 'request-failed';
	level?: string;
	message: string;
	url?: string;
};

export type LayoutShiftSample = {
	startTime: number;
	value: number;
	elements: string[];
};

export type InteractionSample = {
	name: string;
	duration: number;
	inputDelay: number;
	processingDuration: number;
	presentationDelay: number;
	interactionId: number;
	target: string | null;
};

export type NavigationMetrics = {
	wallMs: number;
	shellVisibleMs: number;
	fullDataMs: number | null;
	status: number | null;
	finalUrl: string;
	title: string;
	ttfbMs: number;
	domContentLoadedMs: number;
	loadMs: number;
	firstContentfulPaintMs: number | null;
	largestContentfulPaintMs: number | null;
	inpMs: number | null;
	inpInteraction: InteractionSample | null;
	cls: number;
	layoutShifts: LayoutShiftSample[];
	transferBytes: number;
	resourceCount: number;
	longTaskCount: number;
	longTaskDurationMs: number;
	domElements: number;
	documentHeight: number;
	networkIdle: boolean;
	renderedErrorBoundary: boolean;
};

export type RouteResult = RouteDefinition & {
	cold: NavigationMetrics;
	warm: NavigationMetrics;
	diagnostics: Diagnostic[];
};

export type WorkflowResult = {
	name: string;
	passed: boolean;
	detail: string;
	durationMs: number;
	metrics?: Record<string, number | string>;
};

export type BenchmarkReport = {
	startedAt: string;
	baseUrl: string;
	viewport: { width: number; height: number };
	network: NetworkProfile | null;
	routes: RouteResult[];
	workflows: WorkflowResult[];
	finishedAt: string;
};

export type NetworkProfile = {
	name: string;
	latencyMs: number;
	downloadKbps: number;
	uploadKbps: number;
};
