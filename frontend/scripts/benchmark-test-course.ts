import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { chromium, type BrowserContext } from 'playwright';
import {
	benchmarkRoute,
	createAuthenticatedContext,
	createBenchmarkContext,
	revokeBenchmarkSession
} from './test-course-browser/metrics';
import { printReport, routeFailed } from './test-course-browser/report';
import type {
	BenchmarkReport,
	BrowserRole,
	NetworkProfile,
	RouteDefinition
} from './test-course-browser/types';
import {
	measureGradingSubmissionsNavigation,
	runWorkflow,
	verifyArchiveDownload,
	verifyEmailDelivery,
	verifyGradingNavigation,
	verifyLtiSignIn,
	verifyStudentFeedback,
	verifyStudentSearch,
	type WorkflowEnvironment
} from './test-course-browser/workflows';

type FixtureRuntime = {
	courseSlug: string;
	exercises: Record<string, number>;
	ltiLoginUrl: string;
	students: Record<string, number>;
};

type EmailPlanEntry = {
	alias: string;
	documentId: string;
};

const baseUrl = process.env.HANAMI_TEST_COURSE_URL ?? 'http://localhost:3000';
const backendUrl = process.env.HANAMI_TEST_COURSE_BACKEND_URL ?? 'http://localhost:8088';
const mailpitUrl = process.env.HANAMI_TEST_COURSE_MAILPIT_URL ?? 'http://localhost:8025';
const teacherToken = requiredEnvironmentVariable('HANAMI_FIXTURE_TEACHER_TOKEN');
const studentToken = requiredEnvironmentVariable('HANAMI_FIXTURE_STUDENT_TOKEN');
const frontendServiceSecret = requiredEnvironmentVariable('FRONTEND_SERVICE_SECRET');
const fixtureDirectory = process.env.HANAMI_TEST_COURSE_FIXTURE_DIR ?? process.env.TMPDIR ?? '/tmp';
const runtimePath = join(fixtureDirectory, 'hanami-test-course.json');
const emailPlanPath = join(fixtureDirectory, 'hanami-test-course-email-plan.json');
const outputPath =
	process.env.HANAMI_TEST_COURSE_BENCHMARK_OUTPUT ??
	join(import.meta.dirname, '../../reports/test-course-browser-benchmark.json');
const viewport = {
	width: positiveIntegerEnvironmentVariable('HANAMI_TEST_COURSE_VIEWPORT_WIDTH', 1440),
	height: positiveIntegerEnvironmentVariable('HANAMI_TEST_COURSE_VIEWPORT_HEIGHT', 1000)
};
const network = networkProfile(process.env.HANAMI_TEST_COURSE_NETWORK);
const environment = {
	baseUrl,
	backendUrl,
	frontendServiceSecret,
	settleMs: 750,
	viewport,
	network
};

const runtime = JSON.parse(await readFile(runtimePath, 'utf8')) as FixtureRuntime;
const emailPlan = JSON.parse(await readFile(emailPlanPath, 'utf8')) as EmailPlanEntry[];
const documentId = requiredFixtureValue(
	emailPlan.find((entry) => entry.alias === 'py-data-pipeline')?.documentId,
	'py-data-pipeline document'
);
const exerciseId = requiredFixtureValue(
	runtime.exercises['py-data-pipeline'],
	'py-data-pipeline exercise'
);
const coursePath = `/${runtime.courseSlug}`;
const workflowEnvironment: WorkflowEnvironment = {
	baseUrl,
	mailpitUrl,
	coursePath,
	documentId,
	exerciseId,
	ltiLoginUrl: runtime.ltiLoginUrl
};

const routes: RouteDefinition[] = [
	{ name: 'Landing page', path: '/', role: 'anonymous' },
	{ name: 'Privacy notice', path: '/privacy', role: 'anonymous' },
	{
		name: 'Course sign-in',
		path: '/signin',
		role: 'anonymous'
	},
	{ name: 'Authenticated landing page', path: '/', role: 'teacher' },
	{ name: 'Course entry redirect', path: coursePath, role: 'teacher' },
	{ name: 'Feedback inbox', path: `${coursePath}/feedbacks`, role: 'teacher' },
	{
		name: 'New feedback document',
		path: `${coursePath}/feedbacks/new?student=${runtime.students.student001}`,
		role: 'teacher'
	},
	{
		name: 'Feedback workspace',
		path: `${coursePath}/feedbacks/${documentId}`,
		role: 'teacher'
	},
	{ name: 'Grading overview', path: `${coursePath}/grading`, role: 'teacher' },
	{
		name: 'Grading workspace',
		path: `${coursePath}/grading/${exerciseId}`,
		role: 'teacher'
	},
	{
		name: 'Rubric catalog',
		path: `${coursePath}/grading/rubrics`,
		role: 'teacher'
	},
	{
		name: 'Rubric editor',
		path: `${coursePath}/grading/rubrics/${exerciseId}`,
		role: 'teacher'
	},
	{
		name: 'Submission explorer',
		path: `${coursePath}/grading/submissions`,
		role: 'teacher'
	},
	{ name: 'Course settings', path: `${coursePath}/settings`, role: 'teacher' },
	{ name: 'Student landing page', path: '/', role: 'student' },
	{
		name: 'Published student feedback',
		path: `${coursePath}/feedbacks/${documentId}`,
		role: 'student'
	}
];
const routeFilter = process.env.HANAMI_TEST_COURSE_ROUTE?.trim();
const benchmarkRoutes = routeFilter ? routes.filter((route) => route.name === routeFilter) : routes;
if (benchmarkRoutes.length === 0) {
	throw new Error(`No benchmark route is named "${routeFilter}"`);
}
const runWorkflows = process.env.HANAMI_TEST_COURSE_WORKFLOWS !== 'false';

const hostGateway = process.env.HANAMI_TEST_COURSE_HOST_GATEWAY?.trim();
const browser = await chromium.launch({
	headless: true,
	args: hostGateway ? [`--host-resolver-rules=MAP localhost ${hostGateway}`] : []
});
const contexts = new Map<BrowserRole, BrowserContext>();
const report: BenchmarkReport = {
	startedAt: new Date().toISOString(),
	baseUrl,
	viewport,
	network,
	routes: [],
	workflows: [],
	finishedAt: ''
};
let cleanupFailure: unknown;

try {
	contexts.set('anonymous', await createBenchmarkContext(browser, environment));
	contexts.set(
		'teacher',
		await createAuthenticatedContext(browser, environment, teacherToken, 'teacher')
	);
	contexts.set(
		'student',
		await createAuthenticatedContext(browser, environment, studentToken, 'student')
	);
	for (const route of benchmarkRoutes) {
		const context = requiredContext(contexts, route.role);
		await prepareRoute(context, route);
	}

	for (const route of benchmarkRoutes) {
		const context = requiredContext(contexts, route.role);
		console.log(`Benchmarking ${route.name}`);
		report.routes.push(await benchmarkRoute(context, route, environment));
	}

	if (runWorkflows) {
		const teacherContext = requiredContext(contexts, 'teacher');
		const studentContext = requiredContext(contexts, 'student');
		report.workflows.push(
			await runWorkflow('A+ LTI sign-in', () => verifyLtiSignIn(browser, workflowEnvironment))
		);
		report.workflows.push(
			await runWorkflow('Student search and selection', () =>
				verifyStudentSearch(teacherContext, workflowEnvironment)
			)
		);
		report.workflows.push(
			await runWorkflow('Feedback email delivery', () =>
				verifyEmailDelivery(teacherContext, workflowEnvironment)
			)
		);
		report.workflows.push(
			await runWorkflow('Submission ZIP download', () =>
				verifyArchiveDownload(teacherContext, workflowEnvironment)
			)
		);
		report.workflows.push(
			await runWorkflow('Grading submissions navigation', () =>
				measureGradingSubmissionsNavigation(teacherContext, workflowEnvironment)
			)
		);
		report.workflows.push(
			await runWorkflow('Grading step navigation', () =>
				verifyGradingNavigation(teacherContext, workflowEnvironment)
			)
		);
		report.workflows.push(
			await runWorkflow('Published feedback access', () =>
				verifyStudentFeedback(studentContext, workflowEnvironment)
			)
		);
	}
} finally {
	report.finishedAt = new Date().toISOString();
	await mkdir(dirname(outputPath), { recursive: true });
	await writeFile(outputPath, `${JSON.stringify(report, null, 2)}\n`);
	const cleanup = await Promise.allSettled(
		[...contexts.values()].map(async (context) => {
			try {
				await revokeBenchmarkSession(context, environment);
			} finally {
				await context.close();
			}
		})
	);
	await browser.close();
	const rejectedCleanup = cleanup.find((result) => result.status === 'rejected');
	if (rejectedCleanup?.status === 'rejected') cleanupFailure = rejectedCleanup.reason;
}

printReport(report, outputPath);
if (cleanupFailure) throw cleanupFailure;
if (report.routes.some(routeFailed) || report.workflows.some((workflow) => !workflow.passed)) {
	process.exitCode = 1;
}

function requiredContext(
	available: Map<BrowserRole, BrowserContext>,
	role: BrowserRole
): BrowserContext {
	const context = available.get(role);
	if (!context) throw new Error(`Missing ${role} browser context`);
	return context;
}

async function prepareRoute(context: BrowserContext, route: RouteDefinition): Promise<void> {
	const page = await context.newPage();
	try {
		const response = await page.goto(`${baseUrl}${route.path}`, { waitUntil: 'commit' });
		if (!response?.ok()) {
			throw new Error(`Preparing ${route.name} returned ${response?.status() ?? 'no response'}`);
		}
	} finally {
		await page.close();
	}
}

function requiredEnvironmentVariable(name: string): string {
	const value = process.env[name]?.trim();
	if (!value) throw new Error(`${name} is required`);
	return value;
}

function positiveIntegerEnvironmentVariable(name: string, fallback: number): number {
	const raw = process.env[name]?.trim();
	if (!raw) return fallback;
	const value = Number(raw);
	if (!Number.isSafeInteger(value) || value <= 0) {
		throw new Error(`${name} must be a positive integer`);
	}
	return value;
}

function networkProfile(value: string | undefined): NetworkProfile | null {
	if (!value?.trim() || value === 'none') return null;
	if (value === '4g') {
		return {
			name: '4g',
			latencyMs: 50,
			downloadKbps: 4_000,
			uploadKbps: 3_000
		};
	}
	throw new Error(`HANAMI_TEST_COURSE_NETWORK must be "none" or "4g"`);
}

function requiredFixtureValue<T>(value: T | undefined, label: string): T {
	if (value === undefined) throw new Error(`Fixture runtime is missing ${label}`);
	return value;
}
