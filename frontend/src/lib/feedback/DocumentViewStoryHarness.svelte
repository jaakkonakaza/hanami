<script lang="ts">
	import { newAnnotation } from '$lib/annotations/annotations';
	import type { Document } from '$lib/documents/schema';
	import { fileKey, type FileRef } from '$lib/submissions/model/file-ref';
	import type { AnnotatedFile } from '$lib/submissions/model/annotated-file';
	import DocumentView, { type LoadSubmissionFiles } from './DocumentView.svelte';

	const ref = (filename: string, submissionId = 5002): FileRef => ({
		weekId: 1,
		module: 'project',
		filename,
		exerciseId: 101,
		submissionId
	});
	const codeRef = ref('main.py');
	const imageRef = ref('architecture.svg');
	const downloadRef = ref('results.csv');
	const missingRef = ref('removed.py', 9999);

	const annotationFor = (id: string, contentHtml: string) =>
		newAnnotation({ startLine: 1, startColumn: 1, endLine: 1, endColumn: 12 }, { id, contentHtml });
	const document: Document = {
		studentId: '42',
		title: 'Final project feedback',
		sharedWithStudent: true,
		blocks: [
			{
				type: 'comment',
				id: 'Summary00001',
				content:
					'<p><strong>Excellent progress.</strong> The design is clear and the tests cover the central behavior.</p>'
			},
			{ type: 'file', id: 'MainFile0001', ref: codeRef },
			{ type: 'file', id: 'ArchFile0001', ref: imageRef },
			{ type: 'file', id: 'ResultFile01', ref: downloadRef },
			{ type: 'file', id: 'MissingFile1', ref: missingRef }
		],
		fileAnnotations: {
			[fileKey(codeRef)]: [
				annotationFor('MainNote0001', '<p>Good separation between parsing and solving.</p>')
			],
			[fileKey(imageRef)]: [
				annotationFor('ImageNote001', '<p>The architecture diagram matches the implementation.</p>')
			],
			[fileKey(downloadRef)]: [
				annotationFor('DownloadNote', '<p>The complete result set is attached.</p>')
			],
			[fileKey(missingRef)]: [
				annotationFor('MissingNote1', '<p>This comment remains available.</p>')
			]
		}
	};

	const previewImage = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(`
		<svg xmlns="http://www.w3.org/2000/svg" width="640" height="260" viewBox="0 0 640 260">
			<rect width="640" height="260" rx="24" fill="#fadae8"/>
			<rect x="70" y="70" width="150" height="120" rx="16" fill="#a8557f"/>
			<rect x="420" y="70" width="150" height="120" rx="16" fill="#315c8c"/>
			<path d="M238 130h164" stroke="#4c4f69" stroke-width="14" stroke-linecap="round"/>
		</svg>
	`)}`;
	const files: AnnotatedFile[] = [
		{
			fileId: fileKey(codeRef),
			filename: codeRef.filename,
			kind: 'code',
			code: {
				paletteId: 'document-view-story',
				palette: [],
				lines: [
					{ line: 1, isTemplate: false, tokens: [{ text: 'def solve(graph):', style: 0 }] },
					{
						line: 2,
						isTemplate: false,
						tokens: [{ text: '    return shortest_path(graph)', style: 0 }]
					}
				]
			}
		},
		{
			fileId: fileKey(imageRef),
			filename: imageRef.filename,
			kind: 'image',
			code: { paletteId: 'image', palette: [], lines: [] },
			image: {
				dataUrl: previewImage,
				aplusUrl: 'https://plus.cs.aalto.fi/submissions/5002/files/architecture.svg'
			}
		},
		{
			fileId: fileKey(downloadRef),
			filename: downloadRef.filename,
			kind: 'download',
			code: { paletteId: 'download', palette: [], lines: [] },
			download: {
				aplusUrl: 'https://plus.cs.aalto.fi/submissions/5002/files/results.csv',
				source: 'file'
			}
		}
	];
	const loadSubmissionFiles: LoadSubmissionFiles = async ({ submissionId }) =>
		submissionId === 9999 ? [] : files;
</script>

<div class="h-dvh">
	<DocumentView
		courseId={7}
		review={{ id: 'Review000001', updatedAtMillis: Date.UTC(2026, 6, 17), doc: document }}
		{loadSubmissionFiles}
	/>
</div>
