import {
	ReviewState,
	type FileBlock,
	ann,
	deferred,
	describe,
	doc,
	expect,
	extraBase,
	extraBest,
	fileKey,
	helloBase,
	helloBest,
	helloOld,
	it,
	loadFiles,
	loadedFilesFor,
	newState,
	parseFileKey,
	reviewUrl,
	saveDocument,
	utilBase,
	utilBest,
	vi,
	week
} from './review-state-test-support';
import { REVIEW_FILE_LOAD_CONCURRENCY } from './review-file-cache.svelte';

describe('resolution', () => {
	it('resolves a bare locator to the latest-best submission via moduleFiles', () => {
		const state = newState();
		const resolved = state.resolveLocator({
			weekId: 1,
			module: 'exercise1',
			filename: 'hello.py'
		});
		expect(resolved).toEqual({
			weekId: 1,
			module: 'exercise1',
			filename: 'hello.py',
			exerciseId: 101,
			submissionId: 5002
		});
	});

	it('returns null when the student has no submission for the file', () => {
		const state = newState();
		expect(
			state.resolveLocator({ weekId: 1, module: 'exercise1', filename: 'nope.py' })
		).toBeNull();
	});

	it('falls back to the first matching assignment best submission without moduleFiles', () => {
		const structureOnly = { ...week(), moduleFiles: {} };
		const state = newState();
		state.setTree([structureOnly], true);
		const resolved = state.resolveLocator({
			weekId: 1,
			module: 'exercise1',
			filename: 'hello.py'
		});
		expect(resolved?.exerciseId).toBe(101);
		expect(resolved?.submissionId).toBe(5002);
	});
});

describe('openFile', () => {
	it('preserves an explicitly pinned submission reference', async () => {
		const state = newState();
		const key = await state.openFile(parseFileKey(helloOld));

		expect(key).toBe(helloOld);
		expect(loadFiles).toHaveBeenCalledExactlyOnceWith({
			courseId: 7,
			weekId: 1,
			module: 'exercise1',
			exerciseId: 101,
			submissionId: 5001,
			filenames: ['hello.py']
		});
	});

	it('opens and caches the resolved versioned file', async () => {
		const state = newState();
		const key = await state.openFile(utilBase);
		expect(key).toBe(utilBest);
		expect([...state.openKeys]).toEqual([utilBest]);
		expect(loadFiles).toHaveBeenCalledExactlyOnceWith({
			courseId: 7,
			weekId: 1,
			module: 'exercise2',
			exerciseId: 102,
			submissionId: 6001,
			filenames: ['util.py']
		});
		expect(state.cache.get(extraBest)).toBeUndefined();
		await state.openFile(extraBase);
		expect(loadFiles).toHaveBeenCalledTimes(2);
		expect(loadFiles).toHaveBeenLastCalledWith({
			courseId: 7,
			weekId: 1,
			module: 'exercise2',
			exerciseId: 102,
			submissionId: 6001,
			filenames: ['extra.py']
		});
		expect(state.cache.get(extraBest)).toMatchObject({ filename: 'extra.py' });
	});

	it('adopts an existing block for the same file instead of opening the best', async () => {
		const state = newState({
			document: doc({
				blocks: [{ type: 'file', id: 'b1', ref: parseFileKey(helloOld) }],
				fileAnnotations: { [helloOld]: [ann('<p>hi</p>')] }
			})
		});
		const key = await state.openFile(helloBase);
		expect(key).toBe(helloOld);
		expect(state.openKeys.has(helloOld)).toBe(true);
		expect(state.cache.get(helloOld)).toMatchObject({ filename: 'hello.py' });
		const view = state.openFileViews[0];
		expect(view.key).toBe(helloOld);
		expect(view.state).toBe('ready');
		expect(view.fileData?.id).toBe(helloOld);
	});

	it('returns null for an unresolvable file', async () => {
		const state = newState();
		expect(await state.openFile('1/exercise1/nope.py')).toBeNull();
		expect(state.openKeys.size).toBe(0);
	});

	it('keeps an error entry retryable', async () => {
		loadFiles.mockRejectedValueOnce(new Error('boom'));
		const state = newState();
		const key = await state.openFile(helloBase);
		expect(key).toBe(helloBest);
		expect(state.cache.get(helloBest)).toBe('error');
		expect(state.openFileViews[0].state).toBe('error');
		await state.openFile(helloBase);
		expect(state.cache.get(helloBest)).toMatchObject({ filename: 'hello.py' });
	});
});

describe('switchOpenVersion', () => {
	it('atomically swaps the open key of a blockless file', async () => {
		const state = newState();
		const key = (await state.openFile(helloBase))!;
		expect(key).toBe(helloBest);
		const newKey = await state.switchOpenVersion(key, { exerciseId: 101, submissionId: 5001 });
		expect(newKey).toBe(helloOld);
		expect([...state.openKeys]).toEqual([helloOld]);
		expect(state.cache.get(helloOld)).toMatchObject({ grade: 5 });
	});
});

describe('switchVersion (block)', () => {
	it('repoints the block; annotations stay under the version they were authored on', async () => {
		const state = newState({
			document: doc({
				blocks: [{ type: 'file', id: 'b1', ref: parseFileKey(helloBest) }],
				fileAnnotations: { [helloBest]: [ann('<p>hi</p>')] }
			})
		});
		const block = state.doc.blocks[0] as FileBlock;

		await state.switchVersion(block.id, { exerciseId: 101, submissionId: 5001 });

		expect(block.ref).toEqual({
			weekId: 1,
			module: 'exercise1',
			filename: 'hello.py',
			exerciseId: 101,
			submissionId: 5001
		});
		expect(state.doc.fileAnnotations[helloBest]).toHaveLength(1);
		expect(state.orphanedAnnotationKeys).toEqual([helloBest]);
		expect(state.saveStatus.value).toBe('unsaved');
	});

	it('refuses to duplicate another block key', async () => {
		const state = newState({
			document: doc({
				blocks: [
					{
						type: 'file',
						id: 'a',
						ref: {
							weekId: 1,
							module: 'exercise1',
							filename: 'hello.py',
							exerciseId: 101,
							submissionId: 5002
						}
					},
					{
						type: 'file',
						id: 'b',
						ref: {
							weekId: 1,
							module: 'exercise1',
							filename: 'hello.py',
							exerciseId: 101,
							submissionId: 5001
						}
					}
				]
			})
		});
		await state.switchVersion('b', { exerciseId: 101, submissionId: 5002 });
		const blockB = state.doc.blocks[1] as FileBlock;
		expect(blockB.ref.submissionId).toBe(5001);
	});
});

describe('coverage invariant', () => {
	it('reads missing annotation collections without mutating the document', () => {
		const state = newState();

		const annotations = state.annotationsFor(helloBest);
		expect(annotations).toEqual([]);
		expect(state.annotationsFor(helloBest)).toBe(annotations);
		expect(state.doc.fileAnnotations).toEqual({});
		expect(state.saveStatus.value).toBe('idle');
	});

	it('commits a missing annotation collection after an editor change', () => {
		const state = newState();
		const annotations = state.annotationsFor(helloBest);
		const annotation = ann('<p>Nice</p>');

		annotations.push(annotation);
		state.annotationsChanged(helloBest);

		expect(state.doc.fileAnnotations[helloBest]).toBe(annotations);
		expect(state.doc.fileAnnotations[helloBest]).toEqual([annotation]);
		expect(state.doc.blocks).toHaveLength(1);
		expect(state.saveStatus.value).toBe('unsaved');
	});

	it('never fires for empty placeholder annotations', () => {
		const state = newState();
		state.setAnnotationsFor(helloBest, [ann('')]);
		expect(state.doc.blocks).toHaveLength(0);
		expect(state.saveStatus.value).toBe('unsaved');
	});

	it('fires on the first non-empty annotation and appends the block at the end', () => {
		const state = newState({
			document: doc({ blocks: [{ type: 'comment', id: 'c1', content: '<p>x</p>' }] })
		});
		state.setAnnotationsFor(helloBest, [ann('<p>Nice</p>')]);
		expect(state.doc.blocks).toHaveLength(2);
		const block = state.doc.blocks[1] as FileBlock;
		expect(block.type).toBe('file');
		expect(fileKey(block.ref)).toBe(helloBest);
	});

	it('auto-retracts the auto-created block when the annotations empty again', () => {
		const state = newState();
		state.setAnnotationsFor(helloBest, [ann('<p>Nice</p>')]);
		expect(state.doc.blocks).toHaveLength(1);
		state.setAnnotationsFor(helloBest, [ann('')]);
		expect(state.doc.blocks).toHaveLength(0);
	});

	it('never retracts a manually added block', () => {
		const state = newState();
		state.addFileBlock(parseFileKey(helloBest));
		state.setAnnotationsFor(helloBest, [ann('<p>Nice</p>')]);
		expect(state.doc.blocks).toHaveLength(1);
		state.setAnnotationsFor(helloBest, []);
		expect(state.doc.blocks).toHaveLength(1);
	});

	it('does not repair pre-existing orphaned keys', () => {
		const orphans = { [helloOld]: [ann('<p>old</p>')] };
		const state = newState({ document: doc({ fileAnnotations: orphans }) });
		expect(state.doc.blocks).toHaveLength(0);
		expect(state.orphanedAnnotationKeys).toEqual([helloOld]);
		state.setAnnotationsFor(helloOld, orphans[helloOld]);
		expect(state.doc.blocks).toHaveLength(0);
	});
});

describe('orphanedAnnotationKeys', () => {
	it('lists keys with non-empty annotations and no block, ignoring empties', () => {
		const state = newState({
			document: doc({
				blocks: [
					{
						type: 'file',
						id: 'a',
						ref: {
							weekId: 1,
							module: 'exercise1',
							filename: 'hello.py',
							exerciseId: 101,
							submissionId: 5002
						}
					}
				],
				fileAnnotations: {
					[helloBest]: [ann('<p>covered</p>')],
					[helloOld]: [ann('<p>orphan</p>')],
					[utilBest]: [ann('')]
				}
			})
		});
		expect(state.orphanedAnnotationKeys).toEqual([helloOld]);
	});
});

describe('addFileBlock', () => {
	it('returns null for a duplicate fileKey', () => {
		const state = newState();
		const ref = parseFileKey(helloBest);
		expect(state.addFileBlock(ref)).not.toBeNull();
		expect(state.addFileBlock(ref)).toBeNull();
		expect(state.doc.blocks).toHaveLength(1);
	});

	it('allows two blocks for different versions of the same file', () => {
		const state = newState();
		expect(state.addFileBlock(parseFileKey(helloBest))).not.toBeNull();
		expect(state.addFileBlock(parseFileKey(helloOld))).not.toBeNull();
		expect(state.doc.blocks).toHaveLength(2);
	});
});

describe('openAll / closeAll', () => {
	it('opens every enabled descendant with per-file loading → open states', async () => {
		const gates = new Map([
			['101:5002', deferred<void>()],
			['102:6001', deferred<void>()]
		]);
		loadFiles.mockImplementation(async (input) => {
			await gates.get(`${input.exerciseId}:${input.submissionId}`)!.promise;
			return loadedFilesFor(input);
		});
		const state = newState();

		const done = state.openAll('1');
		expect([...state.openKeys]).toEqual([helloBest, utilBest, extraBest]);
		expect(state.openStates.get(helloBase)).toBe('loading');
		expect(state.openStates.get('1/exercise1')).toBe('partial');
		expect(state.openStates.get('1')).toBe('partial');
		expect(state.expandedIds.has('1')).toBe(true);
		expect(state.expandedIds.has('1/exercise2')).toBe(true);

		gates.get('101:5002')!.resolve();
		gates.get('102:6001')!.resolve();
		await done;

		expect(state.openStates.get(helloBase)).toBe('open');
		expect(state.openStates.get('1/exercise1')).toBe('open');
		expect(state.openStates.get('1/exercise2')).toBe('open');
		expect(state.openStates.get('1')).toBe('open');

		state.closeFile(helloBest);
		expect(state.openStates.get(helloBase)).toBeUndefined();
		expect(state.openStates.get('1/exercise1')).toBeUndefined();
		expect(state.openStates.get('1')).toBe('partial');

		state.closeAll('1');
		expect(state.openKeys.size).toBe(0);
		expect(state.openStates.get('1')).toBeUndefined();
	});

	it('loads a multi-file submission once', async () => {
		const state = newState();
		await state.openAll('1/exercise2');
		expect(loadFiles).toHaveBeenCalledOnce();
		expect([...state.openKeys]).toEqual([utilBest, extraBest]);
	});

	it('caps concurrent submission loads', async () => {
		let active = 0;
		let maximumActive = 0;
		loadFiles.mockImplementation(async () => {
			active++;
			maximumActive = Math.max(maximumActive, active);
			await Promise.resolve();
			active--;
			return [];
		});
		const modules = Array.from(
			{ length: REVIEW_FILE_LOAD_CONCURRENCY + 3 },
			(_, index) => `module-${index}`
		);
		const baseAssignment = week().assignments[0];
		const assignments = modules.map((moduleName, index) => ({
			...baseAssignment,
			id: 200 + index,
			moduleName,
			submittableFileNames: [`file-${index}.py`],
			submissionsWithPoints: [
				{ id: 7000 + index, submissionTime: '2025-07-22T10:00:00Z', grade: 1 }
			],
			bestSubmissionId: 7000 + index
		}));
		const state = newState();
		state.setTree(
			[
				{
					...week(),
					modules,
					assignments,
					moduleFiles: Object.fromEntries(
						assignments.map((assignment, index) => [
							assignment.moduleName,
							[
								{
									filename: `file-${index}.py`,
									exerciseId: assignment.id,
									submissionId: assignment.bestSubmissionId
								}
							]
						])
					)
				}
			],
			true
		);

		await state.openAll('1');

		expect(loadFiles).toHaveBeenCalledTimes(modules.length);
		expect(maximumActive).toBe(REVIEW_FILE_LOAD_CONCURRENCY);
	});
});

describe('openFileViews / treeOrderIndex', () => {
	it('orders open files by tree order regardless of opening order', async () => {
		const state = newState();
		await state.openFile(utilBase);
		await state.openFile(helloBase);
		expect(state.openFileViews.map((view) => view.baseId)).toEqual([helloBase, utilBase]);
		expect(state.openFileViews.map((view) => view.state)).toEqual(['ready', 'ready']);
		expect(state.treeOrderIndex(helloBase)).toBe(0);
		expect(state.treeOrderIndex(utilBase)).toBe(1);
		expect(state.treeOrderIndex(extraBase)).toBe(2);
		expect(state.treeOrderIndex('unknown')).toBe(-1);
	});
});

describe("openSource: 'blocks'", () => {
	it('treats the document blocks as the open set', async () => {
		const state = newState({ openSource: 'blocks' });
		const key = await state.openFile(helloBase);
		expect(key).toBe(helloBest);
		expect(state.openKeys.size).toBe(0);
		expect(state.doc.blocks).toHaveLength(1);
		expect(fileKey((state.doc.blocks[0] as FileBlock).ref)).toBe(helloBest);
		expect(state.openStates.get(helloBase)).toBe('open');
		expect(state.fileBlockViews[0].state).toBe('ready');

		await state.openFile(helloBase);
		expect(state.doc.blocks).toHaveLength(1);
	});

	it('closeFile removes the block but keeps annotations (→ orphaned)', async () => {
		const state = newState({ openSource: 'blocks' });
		const key = (await state.openFile(helloBase))!;
		state.setAnnotationsFor(key, [ann('<p>note</p>')]);
		state.closeFile(key);
		expect(state.doc.blocks).toHaveLength(0);
		expect(state.doc.fileAnnotations[key]).toHaveLength(1);
		expect(state.orphanedAnnotationKeys).toEqual([key]);
	});

	it('openAll adds blocks in tree order; closeAll removes them', async () => {
		const state = newState({ openSource: 'blocks' });
		await state.openAll('1');
		expect(state.doc.blocks.map((block) => fileKey((block as FileBlock).ref))).toEqual([
			helloBest,
			utilBest,
			extraBest
		]);
		expect(state.openStates.get('1')).toBe('open');
		state.closeAll('1');
		expect(state.doc.blocks).toHaveLength(0);
	});
});

describe('versionsFor', () => {
	it('lists versions newest first with best flag and per-version comment counts', () => {
		const state = newState({
			document: doc({ fileAnnotations: { [helloBest]: [ann('<p>on best</p>')] } })
		});
		state.setAnnotationsFor(helloOld, [ann('<p>on old</p>'), ann('')]);
		const options = state.versionsFor({ weekId: 1, module: 'exercise1', filename: 'hello.py' });
		expect(options.map((option) => option.submissionId)).toEqual([5002, 5001]);
		expect(options[0]).toMatchObject({
			exerciseId: 101,
			assignmentName: 'Hello',
			isBest: true,
			grade: 8,
			maxPoints: 10,
			commentCount: 1
		});
		expect(options[1]).toMatchObject({ isBest: false, grade: 5, commentCount: 1 });
	});
});

describe('commentCounts', () => {
	it('sums non-empty annotations across versions onto file, module and week ids', () => {
		const state = newState({
			document: doc({
				fileAnnotations: {
					[helloBest]: [ann('<p>a</p>')],
					[helloOld]: [ann('<p>b</p>'), ann('')],
					[utilBest]: [ann('<p>c</p>', { staffOnly: true })]
				}
			})
		});
		expect(state.commentCounts.get(helloBase)).toBe(2);
		expect(state.commentCounts.get(utilBase)).toBe(1);
		expect(state.commentCounts.get('1/exercise1')).toBe(2);
		expect(state.commentCounts.get('1/exercise2')).toBe(1);
		expect(state.commentCounts.get('1')).toBe(3);
	});
});

describe('reviewUrl', () => {
	const current = new URL('https://hanami.test/o1/feedbacks/5?mode=review&tab=x#anchor');

	it('merges owned params and preserves everything else', () => {
		const result = reviewUrl(current, { file: helloBase, mode: 'compose' });
		const parsed = new URL(result, 'https://hanami.test');
		expect(parsed.pathname).toBe('/o1/feedbacks/5');
		expect(parsed.hash).toBe('#anchor');
		expect(parsed.searchParams.get('tab')).toBe('x');
		expect(parsed.searchParams.get('file')).toBe(helloBase);
		expect(parsed.searchParams.get('mode')).toBe('compose');
	});

	it('replaces and deletes owned params', () => {
		expect(reviewUrl(current, { mode: 'compose' })).toBe(
			'/o1/feedbacks/5?mode=compose&tab=x#anchor'
		);
		expect(reviewUrl(current, { mode: null })).toBe('/o1/feedbacks/5?tab=x#anchor');
	});

	it('leaves absent keys untouched and accepts relative strings', () => {
		expect(reviewUrl('/o1/feedbacks/5?mode=review', {})).toBe('/o1/feedbacks/5?mode=review');
	});
});

describe('document-open prefetch', () => {
	it('retains open and document-referenced files beyond the eviction budget', async () => {
		const state = newState({
			document: doc({
				blocks: [{ type: 'file', id: 'util', ref: parseFileKey(utilBest) }],
				fileAnnotations: { [extraBest]: [ann('<p>Referenced</p>')] }
			}),
			initialFiles: [
				...loadedFilesFor({
					courseId: 7,
					weekId: 1,
					module: 'exercise1',
					exerciseId: 101,
					submissionId: 5002
				}),
				...loadedFilesFor({
					courseId: 7,
					weekId: 1,
					module: 'exercise2',
					exerciseId: 102,
					submissionId: 6001
				})
			],
			fileCacheMaxBytes: 1
		});

		expect(state.cache.has(helloBest)).toBe(false);
		expect(state.cache.has(utilBest)).toBe(true);
		expect(state.cache.has(extraBest)).toBe(true);

		await state.openFile(helloBase);

		expect(state.cache.has(helloBest)).toBe(true);
		expect(state.cache.has(utilBest)).toBe(true);
		expect(state.cache.has(extraBest)).toBe(true);
	});

	it('uses server-preloaded files without issuing a duplicate client load', async () => {
		const input = {
			courseId: 7,
			weekId: 1,
			module: 'exercise1',
			exerciseId: 101,
			submissionId: 5002
		};
		const state = newState({
			document: doc({
				blocks: [{ type: 'file', id: 'b1', ref: parseFileKey(helloBest) }]
			}),
			initialFiles: loadedFilesFor(input)
		});

		await Promise.resolve();
		expect(loadFiles).not.toHaveBeenCalled();
		expect(state.fileBlockViews[0]).toMatchObject({
			key: helloBest,
			state: 'ready',
			fileData: { filename: 'hello.py' }
		});
	});

	it('waits for streamed server files before starting the client preload', async () => {
		const input = {
			courseId: 7,
			weekId: 1,
			module: 'exercise1',
			exerciseId: 101,
			submissionId: 5002
		};
		const state = newState({
			document: doc({
				blocks: [{ type: 'file', id: 'b1', ref: parseFileKey(helloBest) }]
			}),
			deferInitialFilePrefetch: true
		});

		await Promise.resolve();
		expect(loadFiles).not.toHaveBeenCalled();

		state.resolveInitialFiles(loadedFilesFor(input));
		await Promise.resolve();

		expect(loadFiles).not.toHaveBeenCalled();
		expect(state.fileBlockViews[0]).toMatchObject({
			key: helloBest,
			state: 'ready',
			fileData: { filename: 'hello.py' }
		});
	});

	it('warms the cache for every file block, not just the first three', async () => {
		const fileBlock = (id: string, module: string, filename: string, submissionId: number) => ({
			type: 'file' as const,
			id,
			ref: {
				weekId: 1,
				module,
				filename,
				exerciseId: module === 'exercise1' ? 101 : 102,
				submissionId
			}
		});
		newState({
			document: doc({
				blocks: [
					fileBlock('b1', 'exercise1', 'hello.py', 5001),
					fileBlock('b2', 'exercise1', 'hello.py', 5002),
					fileBlock('b3', 'exercise2', 'util.py', 6001),
					fileBlock('b4', 'exercise1', 'hello.py', 5003)
				]
			})
		});
		await expect.poll(() => loadFiles.mock.calls.length).toBe(4);
		const submissionIds = loadFiles.mock.calls.map(([input]) => input.submissionId).sort();
		expect(submissionIds).toEqual([5001, 5002, 5003, 6001]);
	});
});

describe('tree views (setTreeView)', () => {
	it('builds the first tree in the server-provided view', () => {
		const state = newState({ initialTreeView: 'assignment' });
		expect(state.treeView).toBe('assignment');
		expect(state.tree[0].children?.map((item) => item.id)).toEqual([
			'1/exercise1@e101',
			'1/exercise2@e102'
		]);
	});

	it('rebuilds the tree as week -> assignment -> pinned files', () => {
		const state = newState();
		state.setTreeView('assignment');
		expect(state.treeView).toBe('assignment');
		const assignments = state.tree[0].children!;
		expect(assignments.map((item) => item.id)).toEqual(['1/exercise1@e101', '1/exercise2@e102']);
		const hello = assignments[0].children![0];
		expect(hello.id).toBe('1/exercise1/hello.py@e101');
		expect(hello.locator).toEqual({
			weekId: 1,
			module: 'exercise1',
			filename: 'hello.py',
			exerciseId: 101
		});
		expect(hello.versionCount).toBe(2);
	});

	it('stamps latestSubmissionTime once a view has been set, in both views', () => {
		const state = newState();
		state.setTreeView('assignment');
		expect(state.tree[0].latestSubmissionTime).toBe(Date.parse('2025-07-22T10:00:00Z'));
		state.setTreeView('module');
		expect(state.tree[0].children![0].children![0].latestSubmissionTime).toBe(
			Date.parse('2025-07-22T10:00:00Z')
		);
	});

	it('resolves an exercise-narrowed locator within that exercise only', () => {
		const state = newState();
		expect(
			state.resolveLocator({
				weekId: 1,
				module: 'exercise1',
				filename: 'hello.py',
				exerciseId: 101
			})
		).toEqual({
			weekId: 1,
			module: 'exercise1',
			filename: 'hello.py',
			exerciseId: 101,
			submissionId: 5002
		});
		expect(
			state.resolveLocator({
				weekId: 1,
				module: 'exercise1',
				filename: 'hello.py',
				exerciseId: 999
			})
		).toBeNull();
	});

	it('mirrors open states under assignment-view node ids', async () => {
		const state = newState();
		await state.openFile(helloBase);
		expect(state.openStates.get(helloBase)).toBe('open');
		expect(state.openStates.get('1/exercise1/hello.py@e101')).toBe('open');
		state.setTreeView('assignment');
		expect(state.openStates.get('1/exercise1@e101')).toBe('open');
		expect(state.openStates.get('1/exercise2@e102')).toBeUndefined();
	});

	it('closeAll on an assignment folder only closes that assignment', async () => {
		const state = newState();
		await state.openFile(helloBase);
		await state.openFile(utilBase);
		state.setTreeView('assignment');
		state.closeAll('1/exercise2@e102');
		expect([...state.openKeys]).toEqual([helloBest]);
		state.closeAll('1/exercise1@e101');
		expect(state.openKeys.size).toBe(0);
	});

	it('treeOrderIndex keeps answering for base ids in assignment view', () => {
		const state = newState();
		state.setTreeView('assignment');
		expect(state.treeOrderIndex(helloBase)).toBe(0);
		expect(state.treeOrderIndex(utilBase)).toBe(1);
	});
});

describe('assignmentCommentCounts', () => {
	it('keys counts by @e ids from each annotation key exercise', () => {
		const state = newState({
			document: doc({
				fileAnnotations: {
					[helloBest]: [ann('on exercise 101')],
					[utilBest]: [ann('on exercise 102'), ann('second')]
				}
			})
		});
		const counts = state.assignmentCommentCounts;
		expect(counts.get('1/exercise1/hello.py@e101')).toBe(1);
		expect(counts.get('1/exercise1@e101')).toBe(1);
		expect(counts.get('1/exercise2/util.py@e102')).toBe(2);
		expect(counts.get('1/exercise2@e102')).toBe(2);
		expect(state.commentCounts.get(helloBase)).toBe(1);
		expect([...state.commentCounts.keys()].some((key) => key.includes('@e'))).toBe(false);
	});
});

describe('seedExpansionFromBlocks', () => {
	const blocks = (): FileBlock[] => [
		{
			type: 'file',
			id: 'b1',
			ref: {
				weekId: 1,
				module: 'exercise1',
				filename: 'hello.py',
				exerciseId: 101,
				submissionId: 5002
			}
		},
		{
			type: 'file',
			id: 'b2',
			ref: {
				weekId: 1,
				module: 'exercise2',
				filename: 'util.py',
				exerciseId: 102,
				submissionId: 6001
			}
		}
	];

	it('seeds week/module/assignment ancestors of every file block, once', () => {
		const state = newState({ document: doc({ blocks: blocks() }) });
		state.seedExpansionFromBlocks();
		expect([...state.expandedIds].sort()).toEqual([
			'1',
			'1/exercise1',
			'1/exercise1@e101',
			'1/exercise2',
			'1/exercise2@e102'
		]);
		state.expandedIds.delete('1/exercise1');
		state.setTree([week()], true);
		state.seedExpansionFromBlocks();
		expect(state.expandedIds.has('1/exercise1')).toBe(false);
	});

	it('no-ops before the tree has loaded', () => {
		const state = new ReviewState({
			courseId: 7,
			studentId: '123',
			lang: 'en',
			document: doc({ blocks: blocks() }),
			documentId: 'd0000001',
			loadFiles,
			saveDocument
		});
		state.seedExpansionFromBlocks();
		expect(state.expandedIds.size).toBe(0);
		state.setTree([week()], false);
		state.seedExpansionFromBlocks();
		expect(state.expandedIds.has('1')).toBe(true);
	});
});

describe('derived file metadata', () => {
	it('does not copy loaded line counts into persisted file blocks', async () => {
		const state = newState({
			document: doc({
				blocks: [{ type: 'file', id: 'b1'.padEnd(12, '0'), ref: parseFileKey(helloBest) }]
			}),
			initialFiles: loadedFilesFor({
				courseId: 7,
				weekId: 1,
				module: 'exercise1',
				exerciseId: 101,
				submissionId: 5002
			})
		});

		const block = state.doc.blocks[0];
		expect(block).not.toHaveProperty('lineCount');
		await vi.advanceTimersByTimeAsync(5_000);
		expect(saveDocument).not.toHaveBeenCalled();
	});

	it('keeps file blocks unchanged when their file loads later', async () => {
		const state = newState({
			document: doc({
				blocks: [{ type: 'file', id: 'b2'.padEnd(12, '0'), ref: parseFileKey(utilBest) }]
			})
		});
		const block = state.doc.blocks[0];
		const before = structuredClone(block);

		await state.openFile(utilBase);
		expect(block).toEqual(before);
	});
});
