import { readdirSync, readFileSync } from 'node:fs';
import { dirname, relative, resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import ts from 'typescript';
import { parse as parseSvelte } from 'svelte/compiler';
import { COURSE_ROUTE_ROLES } from './auth/course-role';

const src = resolve(import.meta.dirname, '..');

function sourceFiles(directory: string): string[] {
	return readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
		const path = resolve(directory, entry.name);
		if (entry.isDirectory()) {
			if (entry.name === 'generated' || entry.name === 'paraglide') return [];
			return sourceFiles(path);
		}
		return /\.(?:ts|svelte)$/.test(entry.name) && !entry.name.includes('.test.') ? [path] : [];
	});
}

function allSourceFiles(directory: string): string[] {
	return readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
		const path = resolve(directory, entry.name);
		if (entry.isDirectory()) {
			if (entry.name === 'generated' || entry.name === 'paraglide') return [];
			return allSourceFiles(path);
		}
		return /\.(?:ts|svelte)$/.test(entry.name) ? [path] : [];
	});
}

const files = sourceFiles(src);
const allFiles = allSourceFiles(src);
const text = (path: string) => readFileSync(path, 'utf8');
const name = (path: string) => relative(src, path);
const libRoot = resolve(src, 'lib');

/**
 * Auth and settings are platform boundaries used by product features rather
 * than peers in the product dependency graph. Every other server-owning
 * directory is discovered as a product feature by default; adding one cannot
 * silently bypass the graph.
 */
const platformFeatureOwners = new Set(['auth', 'settings']);
/** Workspace is a product feature with no server directory of its own. */
const clientOnlyProductFeatureOwners = new Set(['workspace']);
const sharedOwners = new Set([
	'annotations',
	'aplus',
	'assets',
	'components',
	'editor',
	'files',
	'html',
	'http',
	'navbar',
	'navigation',
	'query',
	'server',
	'static-code',
	'stores',
	'utils'
]);
/** Generated owners may be absent until the repository's prepare step runs. */
const generatedOwners = new Set(['paraglide']);

function topLevelDirectories(directory: string): Set<string> {
	return new Set(
		readdirSync(directory, { withFileTypes: true })
			.filter((entry) => entry.isDirectory())
			.map((entry) => entry.name)
	);
}

function serverFeatureOwners(): Set<string> {
	return new Set(
		[...topLevelDirectories(libRoot)].filter((owner) =>
			readdirSync(resolve(libRoot, owner), { withFileTypes: true }).some(
				(entry) => entry.isDirectory() && entry.name === 'server'
			)
		)
	);
}

function productFeatureOwners(): Set<string> {
	const discovered = serverFeatureOwners();
	return new Set([
		...[...discovered].filter((owner) => !platformFeatureOwners.has(owner)),
		...clientOnlyProductFeatureOwners
	]);
}

function isServerModule(path: string): boolean {
	const relativeName = name(path);
	return (
		relativeName === 'hooks.server.ts' ||
		relativeName.startsWith('lib/server/') ||
		relativeName.includes('/server/') ||
		relativeName.endsWith('.server.ts') ||
		relativeName.endsWith('/+server.ts')
	);
}

function scriptText(path: string): string {
	const source = text(path);
	if (!path.endsWith('.svelte')) return source;
	return [...source.matchAll(/<script(?:\s[^>]*)?>([\s\S]*?)<\/script>/g)]
		.map((match) => match[1])
		.join('\n');
}

function moduleScriptText(path: string): string {
	if (!path.endsWith('.svelte')) return scriptText(path);
	return [...text(path).matchAll(/<script(?=[^>]*\bmodule\b)[^>]*>([\s\S]*?)<\/script>/g)]
		.map((match) => match[1])
		.join('\n');
}

function sourceAst(source: string, filename = 'architecture-fixture.ts'): ts.SourceFile {
	return ts.createSourceFile(filename, source, ts.ScriptTarget.Latest, true, ts.ScriptKind.TS);
}

function typescriptAst(path: string): ts.SourceFile {
	return sourceAst(scriptText(path), name(path));
}

function moduleSpecifiers(ast: ts.SourceFile): string[] {
	const found: string[] = [];
	function visit(node: ts.Node): void {
		if (
			(ts.isImportDeclaration(node) || ts.isExportDeclaration(node)) &&
			node.moduleSpecifier &&
			ts.isStringLiteral(node.moduleSpecifier)
		) {
			found.push(node.moduleSpecifier.text);
		} else if (
			ts.isCallExpression(node) &&
			node.expression.kind === ts.SyntaxKind.ImportKeyword &&
			node.arguments.length === 1 &&
			ts.isStringLiteral(node.arguments[0])
		) {
			found.push(node.arguments[0].text);
		}
		node.forEachChild(visit);
	}
	ast.forEachChild(visit);
	return found;
}

function imports(path: string): string[] {
	return moduleSpecifiers(typescriptAst(path));
}

function bindingNames(binding: ts.BindingName): string[] {
	if (ts.isIdentifier(binding)) return [binding.text];
	return binding.elements.flatMap((element) =>
		ts.isOmittedExpression(element) ? [] : bindingNames(element.name)
	);
}

function exportedValueNames(path: string): string[] {
	const found: string[] = [];
	for (const statement of typescriptAst(path).statements) {
		if (ts.isExportAssignment(statement)) {
			found.push('default');
			continue;
		}
		if (ts.isExportDeclaration(statement)) {
			if (statement.isTypeOnly) continue;
			if (!statement.exportClause) {
				found.push(`*:${statement.moduleSpecifier?.getText() ?? ''}`);
				continue;
			}
			if (ts.isNamespaceExport(statement.exportClause)) {
				found.push(statement.exportClause.name.text);
				continue;
			}
			for (const element of statement.exportClause.elements) {
				if (!element.isTypeOnly) found.push(element.name.text);
			}
			continue;
		}
		const modifiers = ts.canHaveModifiers(statement) ? ts.getModifiers(statement) : undefined;
		if (!modifiers?.some((modifier) => modifier.kind === ts.SyntaxKind.ExportKeyword)) continue;
		if (modifiers.some((modifier) => modifier.kind === ts.SyntaxKind.DefaultKeyword)) {
			found.push('default');
			continue;
		}
		if (ts.isVariableStatement(statement)) {
			for (const declaration of statement.declarationList.declarations) {
				found.push(...bindingNames(declaration.name));
			}
		} else if (
			(ts.isFunctionDeclaration(statement) ||
				ts.isClassDeclaration(statement) ||
				ts.isEnumDeclaration(statement)) &&
			statement.name
		) {
			found.push(statement.name.text);
		}
	}
	return found;
}

type LibraryImport = { owner: string; segments: string[] };

function libraryImport(path: string, specifier: string): LibraryImport | null {
	let importedPath: string;
	if (specifier.startsWith('$lib/')) {
		importedPath = specifier.slice('$lib/'.length);
	} else if (specifier.startsWith('.')) {
		const resolvedImport = resolve(dirname(path), specifier);
		importedPath = relative(libRoot, resolvedImport).replaceAll('\\', '/');
		if (importedPath === '..' || importedPath.startsWith('../')) return null;
	} else {
		return null;
	}
	const [owner, ...segments] = importedPath.split('/');
	return owner ? { owner, segments } : null;
}

function valueImportsIn(ast: ts.SourceFile, moduleName: string): string[] {
	const found: string[] = [];
	function visit(node: ts.Node): void {
		if (
			ts.isImportDeclaration(node) &&
			ts.isStringLiteral(node.moduleSpecifier) &&
			node.moduleSpecifier.text === moduleName &&
			node.importClause &&
			node.importClause.phaseModifier !== ts.SyntaxKind.TypeKeyword
		) {
			if (node.importClause.name) found.push(node.importClause.name.text);
			const bindings = node.importClause.namedBindings;
			if (bindings && ts.isNamespaceImport(bindings)) {
				found.push(bindings.name.text);
			} else if (bindings && ts.isNamedImports(bindings)) {
				for (const element of bindings.elements) {
					if (!element.isTypeOnly) found.push(element.name.text);
				}
			}
		}
		node.forEachChild(visit);
	}
	ast.forEachChild(visit);
	return found;
}

function valueImports(path: string, moduleName: string): string[] {
	return valueImportsIn(typescriptAst(path), moduleName);
}

function importedValues(path: string, moduleName: string): string[] {
	const found: string[] = [];
	for (const statement of typescriptAst(path).statements) {
		if (
			!ts.isImportDeclaration(statement) ||
			!ts.isStringLiteral(statement.moduleSpecifier) ||
			statement.moduleSpecifier.text !== moduleName ||
			statement.importClause?.phaseModifier === ts.SyntaxKind.TypeKeyword
		) {
			continue;
		}
		const bindings = statement.importClause?.namedBindings;
		if (!bindings || !ts.isNamedImports(bindings)) continue;
		for (const element of bindings.elements) {
			if (!element.isTypeOnly) found.push(element.propertyName?.text ?? element.name.text);
		}
	}
	return found;
}

function isGeneratedBackendApiImport(path: string, specifier: string): boolean {
	const target = libraryImport(path, specifier);
	return (
		target?.owner === 'server' &&
		target.segments[0] === 'generated' &&
		target.segments[1] === 'backend-api'
	);
}

function generatedBackendApiImportErrors(path: string): string[] {
	const relativeName = name(path);
	const allowedSpecifier =
		relativeName === 'lib/server/backend-client.ts'
			? './generated/backend-api/client'
			: '$lib/server/generated/backend-api';
	const errors: string[] = [];
	const ast = typescriptAst(path);

	function visit(node: ts.Node): void {
		if (
			(ts.isImportDeclaration(node) || ts.isExportDeclaration(node)) &&
			node.moduleSpecifier &&
			ts.isStringLiteral(node.moduleSpecifier) &&
			isGeneratedBackendApiImport(path, node.moduleSpecifier.text)
		) {
			if (node.moduleSpecifier.text !== allowedSpecifier || ts.isExportDeclaration(node)) {
				errors.push(`${relativeName}:${node.moduleSpecifier.text}`);
			} else if (
				ts.isImportDeclaration(node) &&
				(!node.importClause ||
					node.importClause.name !== undefined ||
					(node.importClause.namedBindings !== undefined &&
						ts.isNamespaceImport(node.importClause.namedBindings)))
			) {
				errors.push(`${relativeName}:${node.moduleSpecifier.text}:non-named-import`);
			}
		} else if (
			ts.isCallExpression(node) &&
			node.expression.kind === ts.SyntaxKind.ImportKeyword &&
			node.arguments.length === 1 &&
			ts.isStringLiteral(node.arguments[0]) &&
			isGeneratedBackendApiImport(path, node.arguments[0].text)
		) {
			errors.push(`${relativeName}:${node.arguments[0].text}:dynamic-import`);
		}
		node.forEachChild(visit);
	}
	ast.forEachChild(visit);
	return errors;
}

function generatedOperationsWithoutClient(path: string): string[] {
	const ast = typescriptAst(path);
	const operations = new Set<string>();
	for (const statement of ast.statements) {
		if (
			!ts.isImportDeclaration(statement) ||
			!ts.isStringLiteral(statement.moduleSpecifier) ||
			statement.moduleSpecifier.text !== '$lib/server/generated/backend-api' ||
			statement.importClause?.phaseModifier === ts.SyntaxKind.TypeKeyword
		) {
			continue;
		}
		const bindings = statement.importClause?.namedBindings;
		if (!bindings || !ts.isNamedImports(bindings)) continue;
		for (const element of bindings.elements) {
			if (!element.isTypeOnly) operations.add(element.name.text);
		}
	}

	const violations: string[] = [];
	function visit(node: ts.Node): void {
		if (ts.isIdentifier(node) && operations.has(node.text)) {
			if (ts.isImportSpecifier(node.parent)) return;
			if (ts.isCallExpression(node.parent) && node.parent.expression === node) {
				const options = node.parent.arguments[0];
				const hasClient =
					options !== undefined &&
					ts.isObjectLiteralExpression(options) &&
					options.properties.some((property) => {
						if (ts.isShorthandPropertyAssignment(property) || ts.isPropertyAssignment(property)) {
							return property.name.getText(ast).replaceAll(/['"]/g, '') === 'client';
						}
						return false;
					});
				if (!hasClient) violations.push(`${name(path)}:${node.parent.getStart(ast)}`);
				return;
			}
			violations.push(`${name(path)}:${node.getStart(ast)}`);
		}
		node.forEachChild(visit);
	}
	ast.forEachChild(visit);
	return violations;
}

function callsMember(path: string, member: string): boolean {
	let found = false;
	function visit(node: ts.Node): void {
		if (
			ts.isCallExpression(node) &&
			ts.isPropertyAccessExpression(node.expression) &&
			node.expression.name.text === member
		) {
			found = true;
		}
		node.forEachChild(visit);
	}
	typescriptAst(path).forEachChild(visit);
	return found;
}

function remoteDefinitionErrors(path: string): string[] {
	const errors: string[] = [];
	let definitions = 0;
	function visit(node: ts.Node): void {
		if (ts.isCallExpression(node)) {
			const direct = ts.isIdentifier(node.expression) ? node.expression.text : null;
			const batched =
				ts.isPropertyAccessExpression(node.expression) &&
				ts.isIdentifier(node.expression.expression) &&
				node.expression.expression.text === 'query' &&
				node.expression.name.text === 'batch';
			if (direct === 'query' || direct === 'command' || direct === 'form' || batched) {
				definitions++;
				const hasHandler = node.arguments.some(
					(argument) => ts.isArrowFunction(argument) || ts.isFunctionExpression(argument)
				);
				const input = node.arguments[0];
				const hasInputSchema =
					input !== undefined && !ts.isArrowFunction(input) && !ts.isFunctionExpression(input);
				if (node.arguments.length < 2 || !hasInputSchema || !hasHandler) {
					errors.push(`${name(path)}:${node.getStart()}`);
				}
			}
		}
		node.forEachChild(visit);
	}
	typescriptAst(path).forEachChild(visit);
	if (definitions === 0) errors.push(`${name(path)}:no remote definition`);
	return errors;
}

function svelteNodeTypes(path: string): Set<string> {
	if (!path.endsWith('.svelte')) return new Set();
	const found = new Set<string>();
	const visited = new WeakSet<object>();
	const visit = (value: unknown): void => {
		if (typeof value !== 'object' || value === null || visited.has(value)) return;
		visited.add(value);
		if ('type' in value && typeof value.type === 'string') found.add(value.type);
		for (const child of Object.values(value)) {
			if (Array.isArray(child)) child.forEach(visit);
			else visit(child);
		}
	};
	visit(parseSvelte(text(path), { modern: true }));
	return found;
}

function unwrapExpression(expression: ts.Expression): ts.Expression {
	if (
		ts.isParenthesizedExpression(expression) ||
		ts.isAsExpression(expression) ||
		ts.isTypeAssertionExpression(expression) ||
		ts.isSatisfiesExpression(expression) ||
		ts.isNonNullExpression(expression)
	) {
		return unwrapExpression(expression.expression);
	}
	return expression;
}

function expressionName(expression: ts.Expression): string | undefined {
	const unwrapped = unwrapExpression(expression);
	if (ts.isIdentifier(unwrapped)) return unwrapped.text;
	if (ts.isPropertyAccessExpression(unwrapped)) return unwrapped.name.text;
	return undefined;
}

const mutableConstructors = new Set([
	'HighlightCache',
	'Map',
	'Set',
	'SvelteMap',
	'SvelteSet',
	'WeakMap',
	'WeakSet',
	'WorkLimiter'
]);
const stateFactoryCalls = new Set([
	'$state',
	'createToaster',
	'derived',
	'persistedState',
	'readable',
	'writable'
]);

function containsServerState(expression: ts.Expression): boolean {
	const unwrapped = unwrapExpression(expression);
	if (ts.isConditionalExpression(unwrapped)) {
		return containsServerState(unwrapped.whenTrue) || containsServerState(unwrapped.whenFalse);
	}
	if (ts.isBinaryExpression(unwrapped)) {
		return containsServerState(unwrapped.left) || containsServerState(unwrapped.right);
	}
	if (ts.isNewExpression(unwrapped)) {
		return mutableConstructors.has(expressionName(unwrapped.expression) ?? '');
	}
	if (ts.isCallExpression(unwrapped)) {
		const callee = unwrapExpression(unwrapped.expression);
		if (
			ts.isPropertyAccessExpression(callee) &&
			ts.isIdentifier(callee.expression) &&
			callee.expression.text === '$state'
		) {
			return true;
		}
		return stateFactoryCalls.has(expressionName(callee) ?? '');
	}
	return false;
}

function topLevelMutableBindingsIn(ast: ts.SourceFile): string[] {
	const found: string[] = [];
	for (const statement of ast.statements) {
		if (!ts.isVariableStatement(statement)) continue;
		const mutableDeclaration = (statement.declarationList.flags & ts.NodeFlags.Const) === 0;
		for (const declaration of statement.declarationList.declarations) {
			if (!ts.isIdentifier(declaration.name)) continue;
			if (
				mutableDeclaration ||
				(declaration.initializer !== undefined && containsServerState(declaration.initializer))
			) {
				found.push(declaration.name.text);
			}
		}
	}
	return found;
}

function topLevelMutableBindings(path: string): string[] {
	return topLevelMutableBindingsIn(typescriptAst(path));
}

function createsSharedInstance(expression: ts.Expression): boolean {
	const unwrapped = unwrapExpression(expression);
	if (ts.isConditionalExpression(unwrapped)) {
		return createsSharedInstance(unwrapped.whenTrue) || createsSharedInstance(unwrapped.whenFalse);
	}
	if (ts.isBinaryExpression(unwrapped)) {
		return createsSharedInstance(unwrapped.left) || createsSharedInstance(unwrapped.right);
	}
	if (
		ts.isNewExpression(unwrapped) ||
		ts.isObjectLiteralExpression(unwrapped) ||
		ts.isArrayLiteralExpression(unwrapped)
	) {
		return true;
	}
	if (!ts.isCallExpression(unwrapped)) return false;
	const callee = unwrapExpression(unwrapped.expression);
	if (
		ts.isPropertyAccessExpression(callee) &&
		ts.isIdentifier(callee.expression) &&
		callee.expression.text === '$state'
	) {
		return true;
	}
	return stateFactoryCalls.has(expressionName(callee) ?? '');
}

function exportedMutableInstancesIn(ast: ts.SourceFile): string[] {
	const mutable = new Set<string>();
	const exported = new Set<string>();
	let mutableDefaultExport = false;
	for (const statement of ast.statements) {
		if (ts.isVariableStatement(statement)) {
			const directlyExported = statement.modifiers?.some(
				(modifier) => modifier.kind === ts.SyntaxKind.ExportKeyword
			);
			const mutableDeclaration = (statement.declarationList.flags & ts.NodeFlags.Const) === 0;
			for (const declaration of statement.declarationList.declarations) {
				if (!ts.isIdentifier(declaration.name)) continue;
				const initializer = declaration.initializer;
				if (
					mutableDeclaration ||
					(initializer !== undefined && createsSharedInstance(initializer))
				) {
					mutable.add(declaration.name.text);
				}
				if (directlyExported) exported.add(declaration.name.text);
			}
			continue;
		}
		if (
			ts.isExportDeclaration(statement) &&
			statement.exportClause &&
			ts.isNamedExports(statement.exportClause)
		) {
			for (const element of statement.exportClause.elements) {
				exported.add(element.propertyName?.text ?? element.name.text);
			}
			continue;
		}
		if (ts.isExportAssignment(statement)) {
			const exportedExpression = unwrapExpression(statement.expression);
			if (ts.isIdentifier(exportedExpression)) exported.add(exportedExpression.text);
			else if (createsSharedInstance(exportedExpression)) mutableDefaultExport = true;
		}
	}
	return [
		...[...mutable].filter((binding) => exported.has(binding)),
		...(mutableDefaultExport ? ['default'] : [])
	];
}

function exportedMutableInstances(path: string): string[] {
	const ast = path.endsWith('.svelte')
		? sourceAst(moduleScriptText(path), name(path))
		: typescriptAst(path);
	return exportedMutableInstancesIn(ast);
}

function typeAssertions(path: string, typeName: string): number {
	let found = 0;
	function visit(node: ts.Node): void {
		if (
			(ts.isAsExpression(node) || ts.isTypeAssertionExpression(node)) &&
			ts.isTypeReferenceNode(node.type) &&
			ts.isIdentifier(node.type.typeName) &&
			node.type.typeName.text === typeName
		) {
			found += 1;
		}
		node.forEachChild(visit);
	}
	typescriptAst(path).forEachChild(visit);
	return found;
}

describe('frontend architecture', () => {
	/**
	 * Access is default-deny only if the table is complete: a course route absent from it throws at
	 * runtime, and this turns that into a test failure instead.
	 */
	it('declares a minimum role for every course route', () => {
		const courseRoutes = resolve(src, 'routes/[courseCode=courseCode]');
		const routeIds: string[] = [];
		const walk = (directory: string, id: string): void => {
			for (const entry of readdirSync(directory, { withFileTypes: true })) {
				if (entry.isDirectory()) walk(resolve(directory, entry.name), `${id}/${entry.name}`);
				else if (entry.name === '+page.svelte' || entry.name === '+server.ts') routeIds.push(id);
			}
		};
		walk(courseRoutes, '/[courseCode=courseCode]');
		expect(routeIds.filter((id) => COURSE_ROUTE_ROLES[id] === undefined)).toEqual([]);
	});

	/**
	 * The table owns denial, so a second 403 in a loader would be a rule that can diverge from it.
	 * Role checks that shape content or pick a destination are deliberately still allowed: choosing
	 * which region to load, or sending staff from the student compose page to the list, is not a
	 * denial and belongs next to the code it affects.
	 */
	it('leaves 403 denial to the course route table', () => {
		const loaders = files.filter(
			(path) =>
				name(path).startsWith('routes/[courseCode=courseCode]/') && path.endsWith('.server.ts')
		);
		const violations = loaders
			.filter((path) => name(path) !== 'routes/[courseCode=courseCode]/+layout.server.ts')
			.filter((path) => /error\(\s*403/.test(text(path)));
		expect(violations.map(name)).toEqual([]);
	});

	it('keeps production types explicit without double-cast escape hatches', () => {
		const violations = files.filter((path) =>
			/\bas\s+never\b|\bas\s+unknown\s+as\b/.test(text(path))
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('recognizes re-exports, dynamic imports, and relative library owners', () => {
		const dependencies = moduleSpecifiers(
			sourceAst(`
				export { load } from '$lib/feedback/server/load';
				export * from '../grading/server/api';
				const lazy = import('$lib/review/server/page');
			`)
		);
		expect(dependencies).toEqual([
			'$lib/feedback/server/load',
			'../grading/server/api',
			'$lib/review/server/page'
		]);
		expect(
			libraryImport(resolve(libRoot, 'feedback/server/facade.ts'), '../../grading/server/api')
		).toEqual({ owner: 'grading', segments: ['server', 'api'] });
	});

	it('recognizes mutable server and exported module state through wrappers', () => {
		expect(
			topLevelMutableBindingsIn(
				sourceAst(`
					var mutable = 0;
					const store = writable(0);
					const cache = enabled ? (new Map()) : undefined;
				`)
			).sort()
		).toEqual(['cache', 'mutable', 'store']);
		expect(
			exportedMutableInstancesIn(
				sourceAst(`
					const state = ready ? ({ count: 0 }) : undefined;
					const schema = createSchema();
					const store = writable(0);
					export { state };
					export { schema, store };
					export default (ready ? new Set() : undefined);
				`)
			).sort()
		).toEqual(['default', 'state', 'store']);
	});

	it('keeps code layout styles in the eagerly loaded stylesheet', () => {
		const source = text(resolve(src, 'lib/files/CodeBlockSource.svelte'));
		const page = text(
			resolve(src, 'routes/[courseCode=courseCode]/feedbacks/[documentId]/+page.svelte')
		);
		const styles = text(resolve(src, 'lib/files/codeblock-layout.css'));
		expect(source).not.toContain('<style');
		expect(source).toContain("import './codeblock-layout.css'");
		expect(page).toContain("import '$lib/files/codeblock-layout.css'");
		expect(styles).toContain('.codeblock-root .token');
		expect(styles).toContain('.codeblock-root .code-block .code-line::before');
		expect(styles).toContain('.codeblock-root .template-gap-control');
	});

	it('keeps every remote module behind one feature server facade', () => {
		const remoteFiles = files.filter((path) => path.endsWith('.remote.ts'));
		const violations = remoteFiles.filter((path) => {
			const serverImports = imports(path).filter(
				(specifier) => specifier.includes('/server/') || specifier.startsWith('./server/')
			);
			return serverImports.length !== 1 || imports(path).includes('$lib/server/backend');
		});
		expect(violations.map(name)).toEqual([]);
	});

	it('keeps the Storybook remote mock aligned with every remote value export', () => {
		const remoteExports = new Set(
			files
				.filter((path) => path.endsWith('.remote.ts'))
				.flatMap((path) => exportedValueNames(path))
		);
		const mockExports = exportedValueNames(
			resolve(src, '../.storybook/mocks/remote-mock.ts')
		).sort();
		expect(mockExports).toEqual([...remoteExports].sort());
	});

	it('gives every remote function a Standard Schema input boundary', () => {
		const violations = files
			.filter((path) => path.endsWith('.remote.ts'))
			.flatMap(remoteDefinitionErrors);
		expect(violations).toEqual([]);
	});

	it('keeps server implementations out of browser-safe production modules', () => {
		const violations = files.filter((path) => {
			const relativeName = name(path);
			if (
				relativeName.endsWith('.server.ts') ||
				relativeName.endsWith('/+server.ts') ||
				relativeName.endsWith('.remote.ts') ||
				relativeName.includes('/server/') ||
				relativeName.endsWith('/test-fixtures.ts') ||
				relativeName.includes('.test.') ||
				relativeName.includes('.stories.') ||
				relativeName.includes('StoryHarness.')
			) {
				return false;
			}
			return imports(path).some(
				(specifier) =>
					specifier === 'svelte/server' ||
					specifier.startsWith('$lib/server/') ||
					specifier.includes('/server/')
			);
		});
		expect(violations.map(name)).toEqual([]);
	});

	it('keeps module-level server caches bounded and explicit', () => {
		const approved = new Map([
			['lib/server/backend.ts', new Set(['inflightBackendReads', 'requestTimings'])],
			['lib/server/config.ts', new Set(['weakSecrets'])],
			['lib/server/highlight-cache.server.ts', new Set(['highlightCache', 'highlightWork'])],
			[
				'lib/server/highlighter.ts',
				new Set([
					'CANONICAL_LANGUAGE',
					'LANGUAGE_INFO',
					'grammarFileTypeLoads',
					'highlighterPromise',
					'languageLoads'
				])
			],
			['lib/server/request-origin-policy.ts', new Set(['SAFE_METHODS'])]
		]);
		const serverFiles = files.filter(isServerModule);
		const actual = new Map(
			serverFiles
				.map((path) => [name(path), new Set(topLevelMutableBindings(path))] as const)
				.filter(([, bindings]) => bindings.size > 0)
		);
		expect([...actual].map(([path, bindings]) => [path, [...bindings].sort()])).toEqual(
			[...approved].map(([path, bindings]) => [path, [...bindings].sort()])
		);
	});

	it('keeps remote functions out of domain state', () => {
		const violations = files.filter(
			(path) =>
				path.endsWith('.svelte.ts') &&
				imports(path).some((specifier) => specifier.endsWith('.remote'))
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('keeps the generated backend SDK at the server boundary', () => {
		const violations = files.filter(
			(path) =>
				imports(path).some((specifier) => specifier.includes('generated/backend-api')) &&
				!isServerModule(path)
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('accesses the generated backend SDK only through its canonical barrel and client adapter', () => {
		const violations = files.flatMap(generatedBackendApiImportErrors);
		expect(violations).toEqual([]);
	});

	it('passes a request-scoped client to every generated backend operation', () => {
		const violations = files.flatMap(generatedOperationsWithoutClient);
		expect(violations).toEqual([]);
	});

	it('keeps raw backend transport inside the generated client adapter', () => {
		const rawTransport = new Set(['backendFetch', 'backendServiceFetch']);
		const violations = files.filter(
			(path) =>
				name(path) !== 'lib/server/backend-client.ts' &&
				importedValues(path, '$lib/server/backend').some((value) => rawTransport.has(value))
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('does not decode backend responses outside the transport client', () => {
		const violations = files.filter(
			(path) => callsMember(path, 'json') && name(path) !== 'lib/server/backend.ts'
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('prevents library code from importing route internals', () => {
		const violations = files.filter(
			(path) =>
				name(path).startsWith('lib/') &&
				imports(path).some((specifier) => specifier.includes('routes/'))
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('prevents routes from importing other route modules', () => {
		const violations = files.filter(
			(path) =>
				name(path).startsWith('routes/') &&
				imports(path).some((specifier) => specifier.includes('/routes/'))
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('keeps reusable controllers and models out of route directories', () => {
		const violations = files.filter((path) => {
			const relativeName = name(path);
			if (!relativeName.startsWith('routes/') || path.endsWith('.svelte')) return false;
			if (relativeName.endsWith('/test-fixtures.ts')) return false;
			if (/\/\+[^/]+\.ts$/.test(relativeName)) return false;
			return typescriptAst(path).statements.some(
				(statement) =>
					(ts.isClassDeclaration(statement) ||
						ts.isInterfaceDeclaration(statement) ||
						ts.isTypeAliasDeclaration(statement) ||
						ts.isFunctionDeclaration(statement)) &&
					statement.modifiers?.some((modifier) => modifier.kind === ts.SyntaxKind.ExportKeyword)
			);
		});
		expect(violations.map(name)).toEqual([]);
	});

	it('keeps backend operation paths inside server adapters', () => {
		const violations = files.filter((path) => {
			if (name(path).includes('/server/')) return false;
			let found = false;
			function visit(node: ts.Node): void {
				if (
					ts.isStringLiteralLike(node) &&
					(node.text.startsWith('/internal/frontend') || node.text.startsWith('/api/v1'))
				) {
					found = true;
				}
				node.forEachChild(visit);
			}
			typescriptAst(path).forEachChild(visit);
			return found;
		});
		expect(violations.map(name)).toEqual([]);
	});

	it('renders raw HTML only through the branded renderer', () => {
		const violations = files.filter(
			(path) =>
				svelteNodeTypes(path).has('HtmlTag') && name(path) !== 'lib/html/SanitizedHtml.svelte'
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('constructs sanitized HTML only at approved trust boundaries', () => {
		const approved = new Map<string, Set<string>>([
			[
				'sanitizeEditorHtml',
				new Set([
					'lib/annotations/annotations.ts',
					'lib/code-questions/CodeQuestionWorkspace.svelte',
					'lib/editor/Editor.svelte',
					'lib/editor/LazyEditor.svelte',
					'lib/feedback/DocumentView.svelte',
					'lib/feedback/FeedbackCommentCard.svelte',
					'lib/grading/workspace-ui/AppliedPanel.svelte',
					'lib/grading/workspace-ui/RichTextField.svelte'
				])
			],
			['trustedEditorOutputHtml', new Set(['lib/annotations/annotations.ts'])],
			[
				'serverSanitizedHtml',
				new Set([
					'lib/grading/server/assessment-feedback-renderer.server.ts',
					'lib/grading/server/assessment-feedback-view.server.ts',
					'lib/server/static-markdown.ts'
				])
			],
			['trustedHighlightedHtml', new Set(['lib/editor/MarkdownSourceEditor.svelte'])],
			['trustedStaticHtml', new Set(['lib/emails/FeedbackContent.svelte'])]
		]);
		const actual = files.flatMap((path) => {
			const relativeName = name(path);
			if (
				relativeName.endsWith('.stories.svelte') ||
				relativeName.endsWith('StoryHarness.svelte')
			) {
				return [];
			}
			return valueImports(path, '$lib/html/sanitized-html').map(
				(importName) => `${relativeName}:${importName}`
			);
		});
		const expected = [...approved].flatMap(([importName, paths]) =>
			[...paths].map((relativeName) => `${relativeName}:${importName}`)
		);
		expect(actual.sort()).toEqual(expected.sort());
	});

	it('prevents casting values into sanitized HTML outside its brand module', () => {
		const violations = allFiles.filter(
			(path) =>
				name(path) !== 'lib/html/sanitized-html.ts' && typeAssertions(path, 'SanitizedHtml') > 0
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('prevents cross-feature imports of another feature server implementation', () => {
		const violations = files.filter((path) => {
			const [root, owner] = name(path).split('/');
			if (root !== 'lib') return false;
			return imports(path).some((specifier) => {
				const target = libraryImport(path, specifier);
				return target !== null && target.owner !== owner && target.segments[0] === 'server';
			});
		});
		expect(violations.map(name)).toEqual([]);
	});

	it('classifies every top-level library owner exactly once', () => {
		const topLevel = topLevelDirectories(libRoot);
		const classifications = [
			...productFeatureOwners(),
			...platformFeatureOwners,
			...sharedOwners,
			...[...generatedOwners].filter((owner) => topLevel.has(owner))
		];
		const duplicateClassifications = classifications.filter(
			(owner, index) => classifications.indexOf(owner) !== index
		);
		expect(duplicateClassifications).toEqual([]);
		expect([...new Set(classifications)].sort()).toEqual([...topLevel].sort());
	});

	it('keeps the product feature dependency graph acyclic', () => {
		const serverFeatures = serverFeatureOwners();
		expect([...platformFeatureOwners].filter((owner) => !serverFeatures.has(owner))).toEqual([]);
		const features = productFeatureOwners();
		const dependencies = new Map([...features].map((feature) => [feature, new Set<string>()]));
		for (const path of files) {
			const [root, owner] = name(path).split('/');
			if (root !== 'lib' || !features.has(owner)) continue;
			for (const specifier of imports(path)) {
				const targetOwner = libraryImport(path, specifier)?.owner;
				if (targetOwner && targetOwner !== owner && features.has(targetOwner)) {
					dependencies.get(owner)!.add(targetOwner);
				}
			}
		}

		const visiting = new Set<string>();
		const visited = new Set<string>();
		const path: string[] = [];
		const cycles: string[] = [];
		const visit = (feature: string): void => {
			if (visiting.has(feature)) {
				cycles.push([...path.slice(path.indexOf(feature)), feature].join(' -> '));
				return;
			}
			if (visited.has(feature)) return;
			visiting.add(feature);
			path.push(feature);
			for (const dependency of dependencies.get(feature)!) visit(dependency);
			path.pop();
			visiting.delete(feature);
			visited.add(feature);
		};
		for (const feature of features) visit(feature);
		expect(cycles).toEqual([]);
	});

	it('keeps feature mutations from invalidating unrelated route data', () => {
		const approved = new Set(['lib/auth/TokenForm.svelte']);
		const actual = files
			.filter((path) => valueImports(path, '$app/navigation').includes('invalidateAll'))
			.map(name)
			.sort();
		expect(actual).toEqual([...approved].sort());
	});

	it('keeps SSR-reachable module state immutable', () => {
		const violations = files.flatMap((path) => {
			const relativeName = name(path);
			const ssrReachable =
				relativeName === 'hooks.server.ts' ||
				/\/(?:\+page|\+layout)\.server\.ts$/.test(relativeName) ||
				relativeName.endsWith('/+server.ts');
			return ssrReachable
				? topLevelMutableBindings(path).map((binding) => `${relativeName}:${binding}`)
				: [];
		});
		expect(violations).toEqual([]);
	});

	it('installs the runtime origin guard and routes LTI through SvelteKit', () => {
		const hooks = text(resolve(src, 'hooks.server.ts'));
		const guard = hooks.indexOf('sameOriginHandler(APLUS_URL),');
		const endpoint = text(resolve(src, 'routes/lti/launch/+server.ts'));
		expect(guard).toBeGreaterThan(-1);
		expect(endpoint).toContain('export const POST: RequestHandler');
		expect(endpoint).toContain('handleLtiLaunch(event)');
	});

	it('uses contract-complete fixtures in tests', () => {
		const violations = allFiles.filter(
			(path) =>
				name(path).endsWith('.test.ts') && /\bas\s+never\b|\bas\s+unknown\s+as\b/.test(text(path))
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('keeps Storybook fixtures independent of the current clock', () => {
		const violations = allFiles.filter(
			(path) =>
				/\.(?:stories\.svelte|StoryHarness\.svelte)$/.test(name(path)) &&
				text(path).includes('Date.now()')
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('keeps client reactive state in discoverable state modules', () => {
		const violations = files.filter((path) => {
			if (path.endsWith('.svelte.ts') || isServerModule(path)) return false;
			const ast = path.endsWith('.svelte')
				? sourceAst(moduleScriptText(path), name(path))
				: typescriptAst(path);
			return (
				valueImportsIn(ast, 'svelte/store').length > 0 ||
				valueImportsIn(ast, 'svelte/reactivity').length > 0
			);
		});
		expect(violations.map(name)).toEqual([]);
	});

	it('does not export request-shared app state instances', () => {
		const stateModules = files.filter(
			(path) =>
				path.endsWith('.svelte.ts') ||
				(path.endsWith('.svelte') &&
					!path.endsWith('.stories.svelte') &&
					!path.endsWith('StoryHarness.svelte'))
		);
		const violations = stateModules.flatMap((path) =>
			exportedMutableInstances(path).map((binding) => `${name(path)}:${binding}`)
		);
		expect(violations).toEqual([]);
	});
});

describe('scrolling', () => {
	/**
	 * Overlays are portalled and sized against the viewport, so the shell rules do not reach them.
	 * Detected by what a file renders rather than by its name, since a component that mounts a
	 * dialog is an overlay whatever it is called.
	 */
	const isOverlay = (path: string) =>
		/Dialog|Drawer|TreeSettings/.test(path) || /<App(?:Dialog|Drawer)\b/.test(text(path));
	/** This file quotes every pattern it bans, so it can never scan itself. */
	const rules = allFiles.filter((path) => !path.endsWith('architecture.test.ts'));
	/** Harnesses stand in for the shell, so they alone may build a standalone viewport layout. This
	 *  exemption covers layout shape only; the window and overflow rules below apply everywhere. */
	const layout = rules.filter((path) => !path.endsWith('Harness.svelte'));

	it('sticks content headers to their scroll region rather than to chrome', () => {
		const violations = layout.filter((path) => /sticky[^"'`]*\btop-(?!0\b)/.test(text(path)));
		expect(violations.map(name)).toEqual([]);
	});

	/**
	 * Any viewport height, not only a full one: a pane's height is not the viewport's, so `70vh`
	 * inside a scrolling panel is the same mistake as `100vh` with a smaller number. Viewport widths
	 * are not covered, because a popover capping itself against the screen edge is correct.
	 */
	it('keeps viewport height arithmetic inside AppShell and overlays', () => {
		const violations = layout.filter(
			(path) =>
				!isOverlay(path) &&
				!path.endsWith('AppShell.svelte') &&
				/\b\d+(?:d?vh|svh|lvh)\b/.test(text(path))
		);
		expect(violations.map(name)).toEqual([]);
	});

	/**
	 * A non-zero top offset on a pinned element is the chrome-height chain this architecture
	 * exists to remove. The shell region is a positioning context, so a workspace banner anchors to
	 * the page area instead. Standalone pages outside the shell own the viewport and are exempt.
	 */
	it('pins overlays without restating the chrome height', () => {
		const standalone = new Set(['routes/+layout.svelte']);
		const violations = layout.filter(
			(path) =>
				!isOverlay(path) &&
				!standalone.has(name(path)) &&
				/\b(?:fixed|sticky)\b[^"'`]*\btop-(?!0\b)[\w[]/.test(text(path))
		);
		expect(violations.map(name)).toEqual([]);
	});

	it('never scrolls the window, because the shell has no scrollbar to move', () => {
		const violations = rules.filter((path) =>
			/window\.scroll(?:To|By|Y)\b|document\.scrollingElement/.test(text(path))
		);
		expect(violations.map(name)).toEqual([]);
	});

	/**
	 * A pane does not start at the top of the screen, so its own box is the only correct bound. The
	 * exceptions are the two places allowed to speak for the viewport: `scrollViewportRect`'s fallback
	 * for content outside any region, and the media-query owner. Tests are exempt because they render
	 * a component with no shell around it, so the viewport really is its container.
	 */
	it('measures the scroll region rather than the window', () => {
		const owners = new Set(['lib/utils/scroll.ts', 'lib/workspace/viewport.svelte.ts']);
		const violations = files.filter(
			(path) => !owners.has(name(path)) && /window\.inner(?:Height|Width)\b/.test(text(path))
		);
		expect(violations.map(name)).toEqual([]);
	});

	/** One module owns the breakpoint, so the server and the browser can never disagree about it. */
	it('constructs viewport media queries in exactly one module', () => {
		const offenders = rules.filter(
			(path) =>
				!path.endsWith('viewport.svelte.ts') &&
				/new MediaQuery\(\s*['"`]\(min-(?:width|height)/.test(text(path))
		);
		expect(offenders.map(name)).toEqual([]);
	});

	it('provides the viewport from the app shell, which the isolated fallback relies on', () => {
		const layout = text(resolve(src, 'routes/+layout.svelte'));
		expect(layout).toContain('provideViewport(');
	});

	it('lets course workspaces fill the route scroll region instead of growing the outer scroller', () => {
		const layout = text(resolve(src, 'routes/[courseCode=courseCode]/+layout.svelte'));
		expect(layout).toContain('<ScrollRegion class="flex flex-col">');
	});

	/** A lone `overflow-x-*` computes `overflow-y` to `auto`, silently creating a second scroller. */
	it('pairs every horizontal overflow with an explicit vertical one', () => {
		const violations = rules.filter((path) =>
			text(path)
				.split('\n')
				.some((line) => /overflow-x-(?:auto|scroll)/.test(line) && !/overflow-y-/.test(line))
		);
		expect(violations.map(name)).toEqual([]);
	});
});
