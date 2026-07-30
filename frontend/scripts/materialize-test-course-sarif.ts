import { readFile, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import {
	ANNOTATION_FINGERPRINT,
	annotationToSarifResult,
	commentToResult,
	sarifLog
} from '../src/lib/annotations/sarif';
import type { Annotation } from '../src/lib/annotations/annotations';
import { validateHanamiSarif, validateSarifFiles } from '../src/lib/annotations/sarif-validation';
import { importDocumentFromSarifLog, serializeDocument } from '../src/lib/documents/schema';
import { fileKey } from '../src/lib/submissions/model/file-ref';
import { sourceExcerptForRegion } from '../src/lib/static-code/source-excerpt';
import { langForFilename } from '../src/lib/server/highlighter';
import { deterministicGeneratedId } from '../src/lib/utils/generated-id';
import { relocateWholeLineRegion } from '../src/lib/annotations/test-course-source-anchor';

const FEEDBACK_LANGUAGES = ['python', 'scala'] as const;

function argument(name: string): string {
	const index = process.argv.indexOf(name);
	if (index < 0 || !process.argv[index + 1]) throw new Error(`Missing ${name}`);
	return process.argv[index + 1];
}

const runtime = JSON.parse(await readFile(argument('--runtime'), 'utf8'));
const fixture = JSON.parse(await readFile(argument('--fixture'), 'utf8'));
const courseRoot = argument('--course-root');
const output = argument('--output');
const aliases = JSON.parse(
	await readFile(resolve(courseRoot, 'fixtures/assignment-aliases.json'), 'utf8')
);
const constants = JSON.parse(
	await readFile(resolve(courseRoot, 'fixtures/fixture-constants.json'), 'utf8')
);
const titlePrefix: string = constants.fixtureDocumentTitlePrefix;
const exampleFeedback: Record<string, string> = {
	en: 'The main features work. Next, improve the error handling and explain any design choices that are not obvious from the code.',
	fi: 'Keskeiset toiminnot ovat kunnossa. Korjaa seuraavaksi virhetilanteiden käsittely ja perustele ratkaisut, jotka eivät käy ilmi suoraan koodista.',
	sv: 'De viktigaste funktionerna fungerar. Förbättra sedan felhanteringen och förklara de designval som inte framgår direkt av koden.'
};

const moduleName = (alias: string): string =>
	alias
		.split('-')
		.map((part) => part.charAt(0).toUpperCase() + part.slice(1).toLowerCase())
		.join('');

const converted = [];
for (const [index, source] of fixture.runs[0].results.entries()) {
	const sourceLocation = source.locations[0].physicalLocation;
	const [alias, ...pathParts] = sourceLocation.artifactLocation.uri
		.replace(/^alias:\/\//, '')
		.split('/');
	const filename = pathParts.join('/');
	const example = runtime.documentExamples[alias];
	if (!example) throw new Error(`Unknown assignment alias ${alias}`);
	const feedback = exampleFeedback[example.feedbackLanguage];
	if (!feedback) throw new Error(`Unknown feedback language ${example.feedbackLanguage}`);
	const metadata = aliases[alias];
	const templateSource = await readFile(
		resolve(courseRoot, 'templates', metadata.module, alias, filename),
		'utf8'
	);
	const submittedFile = example.files.find(
		(file: { filename: string; content?: string }) => file.filename === filename
	);
	if (typeof submittedFile?.content !== 'string') {
		throw new Error(`Missing submitted source for ${alias}/${filename}`);
	}
	const sourceText = submittedFile.content;
	const sourceLanguage = await langForFilename(filename, FEEDBACK_LANGUAGES);
	const relocated = relocateWholeLineRegion(templateSource, sourceText, sourceLocation.region);
	const region = relocated.region;
	const excerpt = sourceExcerptForRegion(sourceText, region, sourceLanguage);
	if (!excerpt) throw new Error(`Could not capture source excerpt for ${alias}/${filename}`);
	const annotationId = source.fingerprints?.[ANNOTATION_FINGERPRINT];
	if (typeof annotationId !== 'string') {
		throw new Error(`Missing ${ANNOTATION_FINGERPRINT} for ${alias}/${filename}`);
	}
	const annotationFileKey = fileKey({
		weekId: example.weekId,
		module: example.moduleName ?? moduleName(alias),
		filename,
		exerciseId: runtime.exercises[alias],
		submissionId: example.submissionId
	});
	const nativeAnnotation: Annotation = {
		id: annotationId,
		region,
		markdown: source.message.markdown ?? source.message.text,
		tone: source.level === 'warning' ? 'improve' : 'note',
		staffOnly: false
	};
	const annotation = annotationToSarifResult(annotationFileKey, nativeAnnotation, excerpt);
	const automationId = `course/${runtime.courseId}/student/${example.studentId}/fixture/${alias}`;
	const log = JSON.parse(
		JSON.stringify(
			sarifLog({
				automationId,
				title: `${titlePrefix} ${alias}`,
				results: [
					commentToResult(`### ${aliases[alias].title}\n\n${feedback}`, {
						id: deterministicGeneratedId(`${annotationId}:comment`)
					}),
					annotation
				]
			})
		)
	);
	const profile = validateHanamiSarif(log, automationId);
	if (!profile.valid) throw new Error(`${profile.issue.path}: ${profile.issue.message}`);

	const issue = await validateSarifFiles(profile.log, async () => ({
		code: {
			paletteId: 'raw',
			palette: [],
			lines: sourceText.split('\n').map((text, line) => ({
				line: line + 1,
				isTemplate: false,
				tokens: [{ text, style: -1 }]
			}))
		}
	}));
	if (issue) throw new Error(`${issue.path}: ${issue.message}`);

	const imported = importDocumentFromSarifLog(String(example.studentId), profile.log);
	converted.push({
		alias,
		studentId: example.studentId,
		document: serializeDocument(imported.document),
		sourceExcerpts: imported.sourceExcerpts,
		sourceAnchors: { [nativeAnnotation.id]: relocated.anchor }
	});
	console.log(`Validated SARIF example ${index + 1}: ${alias}/${filename}`);
}

await writeFile(output, JSON.stringify(converted, null, 2) + '\n');
