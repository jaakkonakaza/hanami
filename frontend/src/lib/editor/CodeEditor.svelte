<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import { basicSetup, EditorView } from 'codemirror';
	import { Compartment, EditorState, type Extension } from '@codemirror/state';
	import { json, jsonLanguage } from '@codemirror/lang-json';
	import { lintGutter, setDiagnostics, type Diagnostic } from '@codemirror/lint';
	import { HighlightStyle, syntaxHighlighting } from '@codemirror/language';
	import { tags } from '@lezer/highlight';
	import type { ConfigurationDiagnostic } from '$lib/components/configuration-editor';
	import { jsonCompletionSource, type JsonCompletionSchema } from './json-completion';
	import { semicolonCsvLanguage } from './semicolon-csv-language';

	let {
		code,
		language,
		label,
		diagnostics = [],
		completionSchema,
		onCodeChange
	}: {
		code: string;
		language: string;
		label: string;
		diagnostics?: readonly ConfigurationDiagnostic[];
		completionSchema?: JsonCompletionSchema;
		onCodeChange: (code: string) => void;
	} = $props();

	let element: HTMLElement | null = $state(null);
	let view: EditorView | null = null;
	const languageCompartment = new Compartment();
	let currentLanguage = '';
	let currentCompletionSchema: JsonCompletionSchema | undefined;
	let applyingExternalChange = false;

	const highlightStyle = HighlightStyle.define([
		{
			tag: [tags.keyword, tags.operatorKeyword, tags.controlKeyword],
			color: 'var(--syntax-keyword)'
		},
		{ tag: [tags.bool, tags.null, tags.number], color: 'var(--syntax-constant)' },
		{ tag: [tags.propertyName, tags.definitionKeyword], color: 'var(--syntax-entity)' },
		{ tag: [tags.string, tags.special(tags.string)], color: 'var(--syntax-string)' },
		{ tag: [tags.variableName, tags.typeName], color: 'var(--syntax-variable)' },
		{ tag: [tags.comment, tags.lineComment, tags.blockComment], color: 'var(--syntax-comment)' },
		{ tag: tags.invalid, color: 'var(--color-error-500)', textDecoration: 'underline wavy' }
	]);

	function languageExtension(value: string, schema: JsonCompletionSchema | undefined): Extension {
		if (value === 'json') {
			return [
				json(),
				...(schema ? [jsonLanguage.data.of({ autocomplete: jsonCompletionSource(schema) })] : [])
			];
		}
		return value === 'csv' ? semicolonCsvLanguage : [];
	}

	function codeMirrorDiagnostics(
		items: readonly ConfigurationDiagnostic[],
		documentLength: number
	): Diagnostic[] {
		return items.map((diagnostic) => {
			const from = Math.max(0, Math.min(diagnostic.from, documentLength));
			const to = Math.max(from, Math.min(diagnostic.to, documentLength));
			return {
				from,
				to,
				message: diagnostic.message,
				severity: diagnostic.severity ?? 'error'
			};
		});
	}

	function createEditor(node: HTMLElement) {
		const initialCode = untrack(() => code);
		currentLanguage = untrack(() => language);
		currentCompletionSchema = untrack(() => completionSchema);
		view = new EditorView({
			parent: node,
			state: EditorState.create({
				doc: initialCode,
				extensions: [
					basicSetup,
					languageCompartment.of(languageExtension(currentLanguage, currentCompletionSchema)),
					syntaxHighlighting(highlightStyle),
					lintGutter(),
					EditorView.lineWrapping,
					EditorView.contentAttributes.of({
						'aria-label': untrack(() => label),
						'aria-multiline': 'true'
					}),
					EditorView.updateListener.of((update) => {
						if (!update.docChanged || applyingExternalChange) return;
						onCodeChange(update.state.doc.toString());
					})
				]
			})
		});
	}

	$effect(() => {
		if (element && !view) createEditor(element);
	});

	$effect(() => {
		const nextCode = code;
		const editor = view;
		if (!editor || editor.state.doc.toString() === nextCode) return;
		applyingExternalChange = true;
		try {
			editor.dispatch({
				changes: { from: 0, to: editor.state.doc.length, insert: nextCode }
			});
		} finally {
			applyingExternalChange = false;
		}
	});

	$effect(() => {
		const nextLanguage = language;
		const nextCompletionSchema = completionSchema;
		const editor = view;
		if (
			!editor ||
			(currentLanguage === nextLanguage && currentCompletionSchema === nextCompletionSchema)
		)
			return;
		currentLanguage = nextLanguage;
		currentCompletionSchema = nextCompletionSchema;
		editor.dispatch({
			effects: languageCompartment.reconfigure(
				languageExtension(nextLanguage, nextCompletionSchema)
			)
		});
	});

	$effect(() => {
		const items = diagnostics;
		const editor = view;
		if (!editor) return;
		editor.dispatch(
			setDiagnostics(editor.state, codeMirrorDiagnostics(items, editor.state.doc.length))
		);
	});

	onDestroy(() => {
		view?.destroy();
		view = null;
	});
</script>

<div class="code-editor h-full min-h-0 w-full overflow-hidden" bind:this={element}></div>
