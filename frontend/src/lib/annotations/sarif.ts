import * as v from 'valibot';
import {
	sourceExcerptContainsRegion,
	sourceExcerptSchema,
	sourceLanguageSchema,
	sourcePositionSchema,
	type Annotation,
	type SourceExcerpt,
	type SourceRegion
} from '$lib/annotations/annotations';
import { isAnnotationTone } from '$lib/annotations/tone';
import { deterministicGeneratedId, isGeneratedId } from '$lib/utils/generated-id';
import { markdownToHtml } from '$lib/utils/markdown';

const SARIF_VERSION = '2.1.0';
export const SARIF_SCHEMA_URL =
	'https://docs.oasis-open.org/sarif/sarif/v2.1.0/errata01/os/schemas/sarif-schema-2.1.0.json';
const SARIF_TOOL_NAME = 'Hanami';
export const RULE_ANNOTATION = 'hanami/annotation';
export const RULE_COMMENT = 'hanami/comment';
export const ANNOTATION_FINGERPRINT = 'hanamiAnnotationId/v1';
export const COMMENT_FINGERPRINT = 'hanamiCommentId/v1';

export const SARIF_PROPERTY_CATEGORY_ID = 'hanami/categoryId';
const SARIF_PROPERTY_PHRASE_ID = 'hanami/phraseId';
export const SARIF_PROPERTY_TONE = 'hanami/tone';
export const SARIF_PROPERTY_STAFF_ONLY = 'hanami/staffOnly';
const SARIF_PROPERTY_TRUNCATED_BEFORE = 'hanami/truncatedBefore';
const SARIF_PROPERTY_TRUNCATED_AFTER = 'hanami/truncatedAfter';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const uuidSchema = v.pipe(v.string(), v.regex(UUID_PATTERN));

/**
 * Regions use the line/column form. Lines and columns are 1-based and
 * endColumn is exclusive; columns count UTF-16 code units.
 */
const sarifRegionSchema = v.pipe(
	v.looseObject({
		startLine: sourcePositionSchema,
		startColumn: v.optional(sourcePositionSchema),
		endLine: v.optional(sourcePositionSchema),
		endColumn: v.optional(sourcePositionSchema),
		snippet: v.optional(v.looseObject({ text: v.pipe(v.string(), v.minLength(1)) })),
		sourceLanguage: v.optional(sourceLanguageSchema)
	}),
	v.check(
		(region) => (region.endLine ?? region.startLine) >= region.startLine,
		'endLine must not precede startLine'
	),
	v.check((region) => {
		const endLine = region.endLine ?? region.startLine;
		return (
			endLine !== region.startLine ||
			region.endColumn === undefined ||
			region.endColumn > (region.startColumn ?? 1)
		);
	}, 'endColumn must follow startColumn on a single-line region')
);

const sarifResultSchema = v.looseObject({
	ruleId: v.string(),
	guid: v.optional(uuidSchema),
	kind: v.optional(
		v.picklist(['notApplicable', 'pass', 'fail', 'review', 'open', 'informational'])
	),
	level: v.optional(v.picklist(['none', 'note', 'warning', 'error'])),
	message: v.looseObject({
		text: v.pipe(v.string(), v.minLength(1)),
		markdown: v.optional(v.pipe(v.string(), v.minLength(1))),
		arguments: v.optional(v.array(v.string()))
	}),
	locations: v.optional(
		v.array(
			v.looseObject({
				physicalLocation: v.looseObject({
					artifactLocation: v.looseObject({
						uri: v.string(),
						uriBaseId: v.optional(v.string()),
						index: v.optional(v.number())
					}),
					region: v.optional(sarifRegionSchema),
					contextRegion: v.optional(sarifRegionSchema)
				})
			})
		)
	),
	fingerprints: v.optional(v.record(v.string(), v.string())),
	properties: v.optional(v.record(v.string(), v.unknown()))
});

export type SarifResult = v.InferOutput<typeof sarifResultSchema>;
export type SarifRegion = v.InferOutput<typeof sarifRegionSchema>;

function annotationIdFromSarifResult(result: SarifResult): string | null {
	const fingerprint = result.fingerprints?.[ANNOTATION_FINGERPRINT];
	if (fingerprint !== undefined) return isGeneratedId(fingerprint) ? fingerprint : null;
	return result.guid && UUID_PATTERN.test(result.guid)
		? deterministicGeneratedId(result.guid.toLowerCase())
		: null;
}

export function commentIdFromSarifResult(result: SarifResult): string | null {
	const fingerprint = result.fingerprints?.[COMMENT_FINGERPRINT];
	if (fingerprint !== undefined) return isGeneratedId(fingerprint) ? fingerprint : null;
	return result.guid && UUID_PATTERN.test(result.guid)
		? deterministicGeneratedId(result.guid.toLowerCase())
		: null;
}

function resolveSarifMessage(template: string, args: readonly string[] = []): string | null {
	let resolved = '';
	for (let index = 0; index < template.length;) {
		const character = template[index];
		if (character === '{') {
			if (template[index + 1] === '{') {
				resolved += '{';
				index += 2;
				continue;
			}
			const end = template.indexOf('}', index + 1);
			if (end < 0) return null;
			const argumentIndex = template.slice(index + 1, end);
			if (!/^(?:0|[1-9]\d*)$/.test(argumentIndex)) return null;
			const argument = args[Number(argumentIndex)];
			if (argument === undefined) return null;
			resolved += argument;
			index = end + 1;
			continue;
		}
		if (character === '}') {
			if (template[index + 1] !== '}') return null;
			resolved += '}';
			index += 2;
			continue;
		}
		resolved += character;
		index += 1;
	}
	return resolved.trim() === '' ? null : resolved;
}

function hasValidMessages(result: SarifResult): boolean {
	const args = result.message.arguments ?? [];
	return (
		resolveSarifMessage(result.message.text, args) !== null &&
		(result.message.markdown === undefined ||
			resolveSarifMessage(result.message.markdown, args) !== null)
	);
}

export function messageFromSarifResult(result: SarifResult): string | null {
	return resolveSarifMessage(
		result.message.markdown ?? result.message.text,
		result.message.arguments
	);
}

function mayBeProperContext(region: SarifRegion, context: SarifRegion): boolean {
	const regionEndLine = region.endLine ?? region.startLine;
	const contextEndLine = context.endLine ?? context.startLine;
	if (
		(context.startColumn !== undefined && context.startColumn !== 1) ||
		context.endColumn !== undefined
	) {
		return false;
	}
	if (context.startLine > region.startLine || contextEndLine < regionEndLine) return false;
	return (
		context.startLine < region.startLine ||
		contextEndLine > regionEndLine ||
		(region.startColumn ?? 1) > 1 ||
		region.endColumn !== undefined
	);
}

const annotationPropertyValidators: Record<string, (value: unknown) => boolean> = {
	[SARIF_PROPERTY_CATEGORY_ID]: isGeneratedId,
	[SARIF_PROPERTY_PHRASE_ID]: isGeneratedId,
	[SARIF_PROPERTY_TONE]: isAnnotationTone,
	[SARIF_PROPERTY_STAFF_ONLY]: (value) => typeof value === 'boolean',
	[SARIF_PROPERTY_TRUNCATED_BEFORE]: (value) => typeof value === 'boolean',
	[SARIF_PROPERTY_TRUNCATED_AFTER]: (value) => typeof value === 'boolean'
};
const commentPropertyValidators: Record<string, (value: unknown) => boolean> = {
	[SARIF_PROPERTY_STAFF_ONLY]: (value) => typeof value === 'boolean'
};

function hasValidHanamiProperties(
	result: SarifResult,
	validators: Record<string, (value: unknown) => boolean>
): boolean {
	for (const [key, value] of Object.entries(result.properties ?? {})) {
		if (!key.startsWith('hanami')) continue;
		const validate = validators[key];
		if (!validate || !validate(value)) return false;
	}
	return true;
}

function hasValidHanamiFingerprints(result: SarifResult, allowed: string): boolean {
	for (const [key, value] of Object.entries(result.fingerprints ?? {})) {
		if (!key.startsWith('hanami')) continue;
		if (key !== allowed || !isGeneratedId(value)) return false;
	}
	return true;
}

function hasNoReservedHanamiKeys(value: Record<string, unknown>): boolean {
	return Object.keys(value).every((key) => !key.startsWith('hanami'));
}

function isHanamiResult(result: SarifResult): boolean {
	if (!hasValidMessages(result)) return false;
	if (result.ruleId === RULE_COMMENT) {
		return (
			result.kind === 'informational' &&
			result.level === 'none' &&
			!result.locations?.length &&
			hasValidHanamiProperties(result, commentPropertyValidators) &&
			hasValidHanamiFingerprints(result, COMMENT_FINGERPRINT) &&
			commentIdFromSarifResult(result) !== null
		);
	}
	if (result.ruleId !== RULE_ANNOTATION) return false;
	const physicalLocation = result.locations?.[0]?.physicalLocation;
	const carriesExcerptMetadata =
		Object.hasOwn(result.properties ?? {}, SARIF_PROPERTY_TRUNCATED_BEFORE) ||
		Object.hasOwn(result.properties ?? {}, SARIF_PROPERTY_TRUNCATED_AFTER);
	return (
		result.kind === 'review' &&
		result.level === 'none' &&
		result.locations?.length === 1 &&
		physicalLocation?.region !== undefined &&
		physicalLocation.artifactLocation.uriBaseId === undefined &&
		physicalLocation.artifactLocation.index === undefined &&
		(physicalLocation.contextRegion === undefined ||
			(physicalLocation.contextRegion.snippet !== undefined &&
				mayBeProperContext(physicalLocation.region, physicalLocation.contextRegion) &&
				sourceExcerptFromResult(result) !== null)) &&
		(!carriesExcerptMetadata || sourceExcerptFromResult(result) !== null) &&
		hasValidHanamiProperties(result, annotationPropertyValidators) &&
		hasValidHanamiFingerprints(result, ANNOTATION_FINGERPRINT) &&
		annotationIdFromSarifResult(result) !== null
	);
}

export const sarifLogSchema = v.looseObject({
	$schema: v.literal(SARIF_SCHEMA_URL),
	version: v.literal(SARIF_VERSION),
	runs: v.pipe(
		v.array(
			v.looseObject({
				tool: v.looseObject({
					driver: v.looseObject({ name: v.literal(SARIF_TOOL_NAME) })
				}),
				columnKind: v.literal('utf16CodeUnits'),
				automationDetails: v.looseObject({ id: v.pipe(v.string(), v.minLength(1)) }),
				properties: v.pipe(
					v.looseObject({
						title: v.string(),
						sharedWithStudent: v.boolean()
					}),
					v.check(
						(properties) => hasNoReservedHanamiKeys(properties),
						'Run properties contain unknown reserved Hanami metadata'
					)
				),
				results: v.array(
					v.pipe(
						sarifResultSchema,
						v.check(isHanamiResult, 'Result does not match the Hanami SARIF profile')
					)
				)
			})
		),
		v.length(1)
	)
});

export type HanamiSarifLog = v.InferOutput<typeof sarifLogSchema>;
export type SarifLog = HanamiSarifLog;

/**
 * SARIF messages cannot contain HTML. Markdown messages also require a plain-text fallback.
 */
export function htmlToPlainText(html: string): string {
	return html
		.replace(/<img\b[^>]*\balt=(['"])(.*?)\1[^>]*>/gi, '$2')
		.replace(/<(?:br|\/p|\/div|\/h[1-6])\s*\/?>/gi, '\n')
		.replace(/<li[^>]*>/gi, '\n- ')
		.replace(/<[^>]+>/g, '')
		.replace(/&nbsp;/g, ' ')
		.replace(/&lt;/g, '<')
		.replace(/&gt;/g, '>')
		.replace(/&quot;/g, '"')
		.replace(/&#39;/g, "'")
		.replace(/&amp;/g, '&')
		.replace(/\n{3,}/g, '\n\n')
		.trim();
}

function markdownToPlainText(markdown: string): string {
	return markdown === '' ? '' : htmlToPlainText(markdownToHtml(markdown));
}

function escapeSarifMessage(value: string): string {
	return value.replaceAll('{', '{{').replaceAll('}', '}}');
}

function sarifMessage(markdown: string): SarifResult['message'] {
	if (markdown.trim() === '') throw new TypeError('SARIF messages must not be empty');
	const plainText = markdownToPlainText(markdown) || markdown.trim();
	return {
		text: escapeSarifMessage(plainText),
		markdown: escapeSarifMessage(markdown)
	};
}

const READABLE_PATH_CHARACTERS = /%(?:21|24|26|27|28|29|2A|2B|2C|3A|3B|3D|40)/gi;

export function fileIdToUri(fileId: string): string {
	return fileId
		.split('/')
		.map((segment) =>
			encodeURIComponent(segment).replace(READABLE_PATH_CHARACTERS, (encoded) =>
				decodeURIComponent(encoded)
			)
		)
		.join('/');
}

export function uriToFileId(uri: string): string {
	try {
		return uri.split('/').map(decodeURIComponent).join('/');
	} catch {
		return uri;
	}
}
function nativeRegion(region: SarifRegion): SourceRegion {
	return {
		startLine: region.startLine,
		...(region.startColumn !== undefined ? { startColumn: region.startColumn } : {}),
		...(region.endLine !== undefined ? { endLine: region.endLine } : {}),
		...(region.endColumn !== undefined ? { endColumn: region.endColumn } : {})
	};
}

function sourceExcerptFromResult(result: SarifResult): SourceExcerpt | null {
	const location = result.locations?.[0]?.physicalLocation;
	if (!location?.region) return null;

	const region = nativeRegion(location.region);
	const context = location.contextRegion;
	const excerptRegion = context ?? location.region;
	const text = excerptRegion.snippet?.text;
	if (text === undefined) return null;
	if (
		(excerptRegion.endLine ?? excerptRegion.startLine) !==
		excerptRegion.startLine + text.split('\n').length - 1
	) {
		return null;
	}

	// Store a selected snippet as a source excerpt only when it contains complete lines.
	if (
		context === undefined &&
		((location.region.startColumn ?? 1) !== 1 || location.region.endColumn !== undefined)
	) {
		return null;
	}

	const properties = result.properties;
	const candidate = {
		firstLine: excerptRegion.startLine,
		text,
		...((excerptRegion.sourceLanguage ?? location.region.sourceLanguage)
			? { sourceLanguage: excerptRegion.sourceLanguage ?? location.region.sourceLanguage }
			: {}),
		...(properties?.[SARIF_PROPERTY_TRUNCATED_BEFORE] === true ? { truncatedBefore: true } : {}),
		...(properties?.[SARIF_PROPERTY_TRUNCATED_AFTER] === true ? { truncatedAfter: true } : {})
	};
	const parsed = v.safeParse(sourceExcerptSchema, candidate);
	if (!parsed.success || !sourceExcerptContainsRegion(parsed.output, region)) return null;
	const selected = selectedText(region, parsed.output);
	if (
		selected === null ||
		(location.region.snippet !== undefined && location.region.snippet.text !== selected)
	) {
		return null;
	}
	return parsed.output;
}

function selectedText(region: SourceRegion, excerpt: SourceExcerpt): string | null {
	const lines = excerpt.text.split('\n');
	const startIndex = region.startLine - excerpt.firstLine;
	const endLine = region.endLine ?? region.startLine;
	const endIndex = endLine - excerpt.firstLine;
	if (startIndex < 0 || endIndex < startIndex || endIndex >= lines.length) return null;

	const selected = lines.slice(startIndex, endIndex + 1);
	const startColumn = region.startColumn ?? 1;
	const endColumn = region.endColumn ?? selected[selected.length - 1].length + 1;
	if (
		startColumn > selected[0].length + 1 ||
		endColumn > selected[selected.length - 1].length + 1
	) {
		return null;
	}
	selected[0] = selected[0].slice(startColumn - 1);
	selected[selected.length - 1] = selected[selected.length - 1].slice(
		0,
		endColumn - (startIndex === endIndex ? startColumn : 1)
	);
	return selected.join('\n');
}

function isContext(region: SourceRegion, excerpt: SourceExcerpt, selected: string): boolean {
	const regionStart = region.startLine;
	const regionEnd = region.endLine ?? regionStart;
	const excerptEnd = excerpt.firstLine + excerpt.text.split('\n').length - 1;
	return excerpt.firstLine < regionStart || excerptEnd > regionEnd || excerpt.text !== selected;
}

export function annotationToSarifResult(
	fileId: string,
	annotation: Annotation,
	excerpt?: SourceExcerpt
): SarifResult {
	const parsedExcerpt = excerpt === undefined ? null : v.safeParse(sourceExcerptSchema, excerpt);
	const usableExcerpt =
		parsedExcerpt?.success && sourceExcerptContainsRegion(parsedExcerpt.output, annotation.region)
			? parsedExcerpt.output
			: undefined;
	const properties: Record<string, unknown> = {};
	if (annotation.categoryId !== undefined)
		properties[SARIF_PROPERTY_CATEGORY_ID] = annotation.categoryId;
	if (annotation.phraseId !== undefined) properties[SARIF_PROPERTY_PHRASE_ID] = annotation.phraseId;
	if (annotation.tone !== 'note') properties[SARIF_PROPERTY_TONE] = annotation.tone;
	if (annotation.staffOnly) properties[SARIF_PROPERTY_STAFF_ONLY] = true;
	if (usableExcerpt?.truncatedBefore) properties[SARIF_PROPERTY_TRUNCATED_BEFORE] = true;
	if (usableExcerpt?.truncatedAfter) properties[SARIF_PROPERTY_TRUNCATED_AFTER] = true;

	const region: SarifRegion = { ...annotation.region };
	const physicalLocation: {
		artifactLocation: { uri: string };
		region: SarifRegion;
		contextRegion?: SarifRegion;
	} = {
		artifactLocation: { uri: fileIdToUri(fileId) },
		region
	};
	if (usableExcerpt) {
		const selected = selectedText(annotation.region, usableExcerpt);
		if (selected !== null) {
			if (selected !== '') region.snippet = { text: selected };
			if (usableExcerpt.sourceLanguage) region.sourceLanguage = usableExcerpt.sourceLanguage;
			if (isContext(annotation.region, usableExcerpt, selected)) {
				const contextLines = usableExcerpt.text.split('\n');
				physicalLocation.contextRegion = {
					startLine: usableExcerpt.firstLine,
					endLine: usableExcerpt.firstLine + contextLines.length - 1,
					snippet: { text: usableExcerpt.text },
					...(usableExcerpt.sourceLanguage ? { sourceLanguage: usableExcerpt.sourceLanguage } : {})
				};
			}
		}
	}

	return {
		ruleId: RULE_ANNOTATION,
		kind: 'review',
		level: 'none',
		message: sarifMessage(annotation.markdown),
		locations: [{ physicalLocation }],
		fingerprints: { [ANNOTATION_FINGERPRINT]: annotation.id },
		...(Object.keys(properties).length > 0 ? { properties } : {})
	};
}

export type ImportedSarifAnnotation = {
	fileId: string;
	annotation: Annotation;
	excerpt?: SourceExcerpt;
};

export function annotationFromSarifResult(result: SarifResult): ImportedSarifAnnotation | null {
	if (result.ruleId !== RULE_ANNOTATION) return null;
	const location = result.locations?.[0]?.physicalLocation;
	if (!location?.region) return null;
	const id = annotationIdFromSarifResult(result);
	const markdown = messageFromSarifResult(result);
	if (id === null || markdown === null) return null;

	const properties = result.properties;
	const toneValue = properties?.[SARIF_PROPERTY_TONE];
	const annotation: Annotation = {
		id,
		region: nativeRegion(location.region),
		markdown,
		tone: isAnnotationTone(toneValue) ? toneValue : 'note',
		staffOnly: properties?.[SARIF_PROPERTY_STAFF_ONLY] === true
	};
	const categoryId = properties?.[SARIF_PROPERTY_CATEGORY_ID];
	const phraseId = properties?.[SARIF_PROPERTY_PHRASE_ID];
	if (isGeneratedId(categoryId)) annotation.categoryId = categoryId;
	if (isGeneratedId(phraseId)) annotation.phraseId = phraseId;

	const excerpt = sourceExcerptFromResult(result);

	return {
		fileId: uriToFileId(location.artifactLocation.uri),
		annotation,
		...(excerpt ? { excerpt } : {})
	};
}

export function commentToResult(
	markdown: string,
	options: { id: string; staffOnly?: boolean }
): SarifResult {
	if (!isGeneratedId(options.id)) throw new TypeError('SARIF comments require a valid Hanami id');
	const properties: Record<string, unknown> = {};
	if (options.staffOnly) properties[SARIF_PROPERTY_STAFF_ONLY] = true;
	return {
		ruleId: RULE_COMMENT,
		kind: 'informational',
		level: 'none',
		message: sarifMessage(markdown),
		fingerprints: { [COMMENT_FINGERPRINT]: options.id },
		...(Object.keys(properties).length > 0 ? { properties } : {})
	};
}

export function sarifLog(options: {
	automationId: string;
	title: string;
	sharedWithStudent?: boolean;
	results: SarifResult[];
}): SarifLog {
	return {
		version: SARIF_VERSION,
		$schema: SARIF_SCHEMA_URL,
		runs: [
			{
				tool: { driver: { name: SARIF_TOOL_NAME } },
				columnKind: 'utf16CodeUnits',
				automationDetails: { id: options.automationId },
				properties: {
					title: options.title,
					sharedWithStudent: options.sharedWithStudent ?? false
				},
				results: options.results
			}
		]
	};
}
