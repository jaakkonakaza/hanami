import type { BenchmarkReport, RouteResult } from './types';

export function routeFailed(result: RouteResult): boolean {
	return (
		result.cold.status === null ||
		result.cold.status >= 400 ||
		result.warm.status === null ||
		result.warm.status >= 400 ||
		result.cold.renderedErrorBoundary ||
		result.warm.renderedErrorBoundary ||
		result.cold.shellVisibleMs > 1_000 ||
		result.warm.shellVisibleMs > 500 ||
		result.cold.fullDataMs === null ||
		result.warm.fullDataMs === null ||
		(result.warm.fullDataMs !== null && result.warm.fullDataMs > 1_000) ||
		(result.cold.inpMs !== null && result.cold.inpMs > 200) ||
		(result.warm.inpMs !== null && result.warm.inpMs > 200) ||
		result.cold.cls > 0.1 ||
		result.warm.cls > 0.1 ||
		result.diagnostics.length > 0
	);
}

export function printReport(result: BenchmarkReport, reportPath: string): void {
	console.log('\nFrontend page benchmark');
	console.log(
		'Page'.padEnd(30),
		'Load'.padStart(8),
		'Settled'.padStart(9),
		'TTFB'.padStart(8),
		'FCP'.padStart(8),
		'LCP'.padStart(8),
		'INP'.padStart(8),
		'CLS'.padStart(8),
		'Transfer'.padStart(10),
		'Diagnostics'.padStart(12)
	);
	for (const route of result.routes) {
		console.log(
			route.name.slice(0, 29).padEnd(30),
			`${route.cold.loadMs}ms`.padStart(8),
			`${route.cold.wallMs}ms`.padStart(9),
			`${route.cold.ttfbMs}ms`.padStart(8),
			formatNullableMilliseconds(route.cold.firstContentfulPaintMs).padStart(8),
			formatNullableMilliseconds(route.cold.largestContentfulPaintMs).padStart(8),
			formatInteractionLatency(route.cold.inpMs).padStart(8),
			route.cold.cls.toFixed(4).padStart(8),
			formatBytes(route.cold.transferBytes).padStart(10),
			String(route.diagnostics.length).padStart(12)
		);
	}
	console.log('\nWorkflows');
	for (const workflow of result.workflows) {
		console.log(`${workflow.passed ? 'PASS' : 'FAIL'} ${workflow.name}: ${workflow.detail}`);
	}
	console.log(`\nJSON report: ${reportPath}`);
}

function formatNullableMilliseconds(value: number | null): string {
	return value === null ? 'n/a' : `${value}ms`;
}

function formatInteractionLatency(value: number | null): string {
	return value === null ? '<16ms' : `${value}ms`;
}

function formatBytes(bytes: number): string {
	if (bytes < 1_024) return `${bytes} B`;
	if (bytes < 1_024 * 1_024) return `${rounded(bytes / 1_024)} KiB`;
	return `${rounded(bytes / (1_024 * 1_024))} MiB`;
}

function rounded(value: number): number {
	return Math.round(value * 10) / 10;
}
