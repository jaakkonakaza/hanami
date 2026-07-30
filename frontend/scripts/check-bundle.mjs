import { readFile, stat } from 'node:fs/promises';

const output = new URL('../.svelte-kit/output/client/', import.meta.url);
const manifest = JSON.parse((await readFile(new URL('.vite/manifest.json', output))).toString());
const budgets = JSON.parse(
	(await readFile(new URL('./bundle-budgets.json', import.meta.url))).toString()
);
const { manifest: serverManifest } = await import('../.svelte-kit/output/server/manifest-full.js');
const failures = [];
const sizes = new Map();
const routeSizes = new Map();

async function size(key) {
	if (!sizes.has(key)) sizes.set(key, (await stat(new URL(manifest[key].file, output))).size);
	return sizes.get(key);
}

function importsOf(key, found = new Set()) {
	if (found.has(key)) return found;
	found.add(key);
	for (const imported of manifest[key].imports ?? []) importsOf(imported, found);
	return found;
}

const entries = Object.keys(manifest).filter((key) => manifest[key].isEntry);
const eager = new Set(entries.flatMap((entry) => [...importsOf(entry)]));
for (const key of eager) {
	const bytes = await size(key);
	if (bytes > budgets.eagerChunkBytes) failures.push(`${manifest[key].file} is ${bytes} bytes`);
}

const lazyEntries = [
	'src/lib/course/NewCourseConfigurationEditor.svelte',
	'src/lib/editor/Editor.svelte',
	'src/lib/feedback/DocumentView.svelte',
	'src/lib/review/ui/EmailDialog.svelte',
	'src/lib/review/ui/SarifEditorPanel.svelte'
];
for (const key of lazyEntries) {
	if (!manifest[key]) {
		failures.push(`${key} is missing from the client manifest`);
	} else if (eager.has(key) || !manifest[key].isDynamicEntry) {
		failures.push(`${key} must remain a lazy client entry`);
	}
}

const lazyChunkNames = ['ConfigurationEditorPanel'];
for (const name of lazyChunkNames) {
	const key = Object.keys(manifest).find((candidate) => manifest[candidate].name === name);
	if (!key) {
		failures.push(`${name} is missing from the client manifest`);
	} else if (eager.has(key)) {
		failures.push(`${name} must remain lazy`);
	}
}

const routes = new Map(serverManifest._.routes.map((route) => [route.id, route]));
for (const [routeId, limit] of Object.entries(budgets.routes)) {
	const route = routes.get(routeId);
	if (!route?.page) {
		failures.push(`${routeId} is missing from the server route manifest`);
		continue;
	}
	const nodeIndexes = [...route.page.layouts, route.page.leaf];
	const nodeEntries = nodeIndexes
		.map((index) => `.svelte-kit/generated/client-optimized/nodes/${index}.js`)
		.filter((key) => manifest[key]);
	const routeEntries = new Set(nodeEntries.flatMap((entry) => [...importsOf(entry)]));
	let total = 0;
	for (const key of routeEntries) total += await size(key);
	routeSizes.set(routeId, total);
	if (total > limit) failures.push(`${routeId} loads ${total} eager bytes; limit is ${limit}`);
}

const shikiModules = Object.keys(manifest).filter((key) => key.includes('node_modules/shiki/'));
if (shikiModules.length > 0) failures.push('Shiki is present in the client manifest');
const highlightLanguages = Object.keys(manifest).filter((key) =>
	key.includes('node_modules/highlight.js/es/languages/')
);
if (highlightLanguages.length > 40) {
	failures.push(
		`${highlightLanguages.length} Highlight.js grammars are present in the client manifest`
	);
}

if (failures.length > 0) {
	for (const failure of failures) console.error(failure);
	process.exitCode = 1;
} else {
	console.log(
		`Checked ${eager.size} eager client chunks and ${Object.keys(budgets.routes).length} route budgets`
	);
}

if (process.argv.includes('--report')) {
	for (const [routeId, bytes] of routeSizes) {
		const limit = budgets.routes[routeId];
		console.log(`${routeId}\t${bytes}\t${limit}`);
	}
}
