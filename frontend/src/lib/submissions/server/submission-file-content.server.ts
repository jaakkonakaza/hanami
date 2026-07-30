import { highlightToLines, langForFilename } from '$lib/server/highlighter';
import { emptyLineData } from '$lib/files/highlight-model';
import { isImageFilename, mimeForImageFilename } from '$lib/files/images';
import type { FilePreview, ImageData } from '$lib/files/models';
import { createHash } from 'node:crypto';
import * as v from 'valibot';
import {
	absoluteHttpUrlSchema,
	nonNegativeSafeIntegerSchema,
	positiveSafeIntegerSchema
} from '$lib/http/runtime-schema';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import { cachedHighlight } from '$lib/server/highlight-cache.server';
import { lineDataWeight, optionalStringWeight } from '$lib/server/highlight-weight';
import { SUBMISSION_CONTENT_LIMITS } from '$lib/submissions/submission-content-limits';
import { COURSE_CONFIGURATION_LIMITS, TAG_SLUG } from '$lib/course/course-configuration-validation';

export type FileContent = FilePreview & {
	unchangedLines: number[];
};

const canonicalBase64 = /^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/;
const maxInlineBase64Chars = 4 * Math.ceil(SUBMISSION_CONTENT_LIMITS.inlineFileBytes / 3);
const boundedUrlSchema = v.pipe(
	absoluteHttpUrlSchema,
	v.maxLength(COURSE_CONFIGURATION_LIMITS.urlChars)
);
const filenameSchema = v.pipe(
	v.string(),
	v.nonEmpty(),
	v.maxLength(SUBMISSION_CONTENT_LIMITS.filenameChars),
	v.check(
		(filename) =>
			!filename.startsWith('/') &&
			!filename.includes('\\') &&
			!filename
				.split('/')
				.some((segment) => segment === '' || segment === '.' || segment === '..') &&
			![...filename].some((character) => /\p{Cc}/u.test(character)),
		'Filename must be a normalized relative path'
	)
);
const unchangedLinesSchema = v.pipe(
	v.array(nonNegativeSafeIntegerSchema),
	v.maxLength(SUBMISSION_CONTENT_LIMITS.unchangedLines),
	v.check(
		(lines) => lines.every((line, index) => index === 0 || line > lines[index - 1]),
		'Unchanged line indexes must be strictly increasing'
	)
);
const boundedPointsSchema = v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(MAX_GRADING_POINTS));

const inlineFile = v.object({
	filename: filenameSchema,
	preview: v.literal('INLINE'),
	contentBase64: v.pipe(v.string(), v.maxLength(maxInlineBase64Chars), v.regex(canonicalBase64)),
	downloadUrl: v.nullable(boundedUrlSchema),
	downloadKind: v.nullable(v.picklist(['FILE', 'ARCHIVE'])),
	previewReason: v.null(),
	unchangedLines: unchangedLinesSchema,
	matchesTemplate: v.boolean()
});

const downloadOnlyFile = v.object({
	filename: filenameSchema,
	preview: v.literal('DOWNLOAD_ONLY'),
	contentBase64: v.null(),
	downloadUrl: boundedUrlSchema,
	downloadKind: v.picklist(['FILE', 'ARCHIVE']),
	previewReason: v.literal('TOO_LARGE'),
	unchangedLines: unchangedLinesSchema,
	matchesTemplate: v.boolean()
});

export const submissionContentBundleSchema = v.pipe(
	v.object({
		id: positiveSafeIntegerSchema,
		exerciseId: positiveSafeIntegerSchema,
		maxPoints: boundedPointsSchema,
		status: v.picklist(['initialized', 'waiting', 'ready', 'error', 'rejected', 'unofficial']),
		grade: boundedPointsSchema,
		submittedAt: v.nullable(
			v.pipe(
				v.string(),
				v.nonEmpty(),
				v.maxLength(SUBMISSION_CONTENT_LIMITS.submissionTimestampChars)
			)
		),
		submitterIds: v.pipe(
			v.array(positiveSafeIntegerSchema),
			v.minLength(1),
			v.maxLength(SUBMISSION_CONTENT_LIMITS.submitters),
			v.check(
				(ids) => ids.every((id, index) => index === 0 || id > ids[index - 1]),
				'Submitter IDs must be strictly increasing'
			)
		),
		htmlUrl: boundedUrlSchema,
		feedbackHtml: v.string(),
		tags: v.pipe(
			v.array(v.pipe(v.string(), v.regex(TAG_SLUG))),
			v.maxLength(SUBMISSION_CONTENT_LIMITS.tags),
			v.check((tags) => new Set(tags).size === tags.length, 'Submission tags must be unique')
		),
		files: v.pipe(
			v.array(v.variant('preview', [inlineFile, downloadOnlyFile])),
			v.maxLength(SUBMISSION_CONTENT_LIMITS.files)
		)
	}),
	v.check(({ grade, maxPoints }) => grade <= maxPoints, 'Grade must not exceed maximum points'),
	v.check(
		({ files }) => new Set(files.map(({ filename }) => filename)).size === files.length,
		'Submission filenames must be unique'
	)
);

export type SubmissionContentBundle = v.InferOutput<typeof submissionContentBundleSchema>;

const MAX_INLINE_IMAGE_BYTES = 5 * 1024 * 1024;

function highlightCacheKey(
	filename: string,
	language: string,
	contentBase64: string,
	unchangedLines: number[]
) {
	return createHash('sha256')
		.update(filename)
		.update('\0')
		.update(language)
		.update('\0')
		.update(contentBase64)
		.update('\0')
		.update(unchangedLines.join(','))
		.digest('base64url');
}

function fileContentWeight(content: FileContent): number {
	let weight = lineDataWeight(content.code) + content.unchangedLines.length * 8;
	if (content.image) {
		weight +=
			128 +
			optionalStringWeight(content.image.dataUrl ?? undefined) +
			optionalStringWeight(content.image.aplusUrl);
	}
	return weight;
}

export async function loadInlineFileContent(
	file: SubmissionContentBundle['files'][number] & { aplusUrl: string },
	highlightLanguages: readonly string[]
): Promise<FileContent> {
	if (file.preview === 'DOWNLOAD_ONLY') {
		return {
			code: emptyLineData(),
			unchangedLines: [],
			kind: 'download',
			download: {
				aplusUrl: file.aplusUrl,
				source: file.downloadKind === 'ARCHIVE' ? 'archive' : 'file'
			}
		};
	}
	if (isImageFilename(file.filename)) {
		const bytes = Buffer.from(file.contentBase64, 'base64');
		const mime = mimeForImageFilename(file.filename);
		const image: ImageData = {
			dataUrl:
				bytes.byteLength <= MAX_INLINE_IMAGE_BYTES
					? `data:${mime};base64,${file.contentBase64}`
					: null,
			aplusUrl: file.aplusUrl
		};
		return { code: emptyLineData(), unchangedLines: [], kind: 'image', image };
	}
	const language = await langForFilename(file.filename, highlightLanguages);
	const key = highlightCacheKey(file.filename, language, file.contentBase64, file.unchangedLines);
	const sourceBytes = Math.floor((file.contentBase64.length * 3) / 4);
	return await cachedHighlight<FileContent>(
		'submission',
		key,
		sourceBytes,
		async () => {
			const bytes = Buffer.from(file.contentBase64, 'base64');
			const text = bytes.toString('utf8');
			const code = await highlightToLines({
				code: text,
				lang: language,
				unchangedLines: file.unchangedLines
			});
			return { code, unchangedLines: file.unchangedLines, kind: 'code' };
		},
		fileContentWeight
	);
}
