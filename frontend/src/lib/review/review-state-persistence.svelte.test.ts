import {
	ann,
	deferred,
	describe,
	doc,
	expect,
	helloBest,
	it,
	newState,
	parseFileKey,
	saveDocument,
	utilBest,
	vi
} from './review-state-test-support';

describe('save', () => {
	it('uses each persisted document revision for the next save', async () => {
		saveDocument.mockReset();
		saveDocument
			.mockResolvedValueOnce({
				success: true,
				documentId: 'd0000001',
				updatedAtMillis: 101
			})
			.mockResolvedValueOnce({
				success: true,
				documentId: 'd0000001',
				updatedAtMillis: 102
			});
		const state = newState({ updatedAtMillis: 100 });

		await expect(state.save()).resolves.toBe(true);
		state.markUnsaved();
		await expect(state.save()).resolves.toBe(true);

		expect(saveDocument.mock.calls[0][0].expectedUpdatedAtMillis).toBe(100);
		expect(saveDocument.mock.calls[1][0].expectedUpdatedAtMillis).toBe(101);
		expect(state.updatedAtMillis).toBe(102);
	});

	it('answers a save with no edits since the last one without posting again', async () => {
		saveDocument.mockReset();
		saveDocument.mockResolvedValue({
			success: true,
			documentId: 'd0000001',
			updatedAtMillis: 101
		});
		const state = newState({ updatedAtMillis: 100 });
		state.markUnsaved();

		// The email preflight saving right after an autosave is the shape this guards: the second
		// save must settle from the first instead of posting a byte-identical document.
		await expect(state.save()).resolves.toBe(true);
		await expect(state.save()).resolves.toBe(true);

		expect(saveDocument).toHaveBeenCalledTimes(1);

		state.markUnsaved();
		await expect(state.save()).resolves.toBe(true);
		expect(saveDocument).toHaveBeenCalledTimes(2);
	});

	it('sends the document payload without empty annotation keys and reports creation', async () => {
		const onDocumentCreated = vi.fn();
		const state = newState({
			document: doc({
				blocks: [{ type: 'file', id: 'b1', ref: parseFileKey(helloBest) }],
				fileAnnotations: { [helloBest]: [ann('<p>a</p>')], [utilBest]: [] }
			}),
			documentId: null,
			onDocumentCreated
		});
		await expect(state.save()).resolves.toBe(true);

		expect(saveDocument).toHaveBeenCalledTimes(1);
		const payload = saveDocument.mock.calls[0][0];
		expect(payload.courseId).toBe(7);
		expect(payload.studentId).toBe('123');
		expect(payload.documentId).toBeNull();
		expect(payload.document.blocks).toHaveLength(1);
		expect(Object.keys(payload.document.fileAnnotations)).toEqual([helloBest]);

		expect(state.documentId).toBe('n3wD0cId');
		expect(onDocumentCreated).toHaveBeenCalledExactlyOnceWith('n3wD0cId');
		expect(state.saveStatus.value).toBe('saved');
	});

	it('flags an error status when saving fails', async () => {
		saveDocument.mockRejectedValueOnce(new Error('boom'));
		const state = newState();
		await expect(state.save()).resolves.toBe(false);
		expect(state.saveStatus.value).toBe('error');
	});

	it('keeps a revision conflict until reload without retrying', async () => {
		saveDocument.mockResolvedValueOnce({
			success: false,
			conflict: true
		});
		const state = newState();
		state.title = 'Stale edit';

		await expect(state.save()).resolves.toBe(false);
		expect(state.conflicted).toBe(true);
		expect(state.saveStatus.value).toBe('conflict');

		state.title = 'Still stale';
		await vi.advanceTimersByTimeAsync(2000);
		await expect(state.save()).resolves.toBe(false);
		expect(saveDocument).toHaveBeenCalledOnce();
		expect(state.saveStatus.value).toBe('conflict');
	});

	it('serializes overlapping draft saves and reuses the created document id', async () => {
		const first = deferred<{ success: boolean; documentId: string }>();
		const second = deferred<{ success: boolean; documentId: string }>();
		saveDocument.mockReset();
		saveDocument
			.mockImplementationOnce(() => first.promise)
			.mockImplementationOnce(() => second.promise);
		const onDocumentCreated = vi.fn();
		const state = newState({ documentId: null, onDocumentCreated });

		const firstSave = state.save();
		// An edit while the first save is in flight is what makes a second post necessary at all;
		// without one the queued save settles from the first.
		state.markUnsaved();
		const secondSave = state.save();
		expect(saveDocument).toHaveBeenCalledTimes(1);
		expect(saveDocument.mock.calls[0][0].documentId).toBeNull();

		first.resolve({ success: true, documentId: 'created-1' });
		await firstSave;
		await Promise.resolve();
		expect(saveDocument).toHaveBeenCalledTimes(2);
		expect(saveDocument.mock.calls[1][0].documentId).toBe('created-1');

		second.resolve({ success: true, documentId: 'created-1' });
		await expect(secondSave).resolves.toBe(true);
		expect(onDocumentCreated).toHaveBeenCalledExactlyOnceWith('created-1');
	});

	it('keeps edits made during persistence unsaved', async () => {
		const request = deferred<{ success: boolean; documentId: string }>();
		saveDocument.mockImplementationOnce(() => request.promise);
		const state = newState();
		state.title = 'First edit';

		const saving = state.save();
		state.title = 'Newer edit';
		request.resolve({ success: true, documentId: 'd0000001' });

		await expect(saving).resolves.toBe(true);
		expect(state.saveStatus.value).toBe('unsaved');
		state.dispose();
	});

	it('suppresses creation callbacks and status writes after disposal', async () => {
		const request = deferred<{ success: boolean; documentId: string }>();
		saveDocument.mockImplementationOnce(() => request.promise);
		const onDocumentCreated = vi.fn();
		const state = newState({ documentId: null, onDocumentCreated });

		const saving = state.save();
		state.dispose();
		state.saveStatus.value = 'idle';
		request.resolve({ success: true, documentId: 'created-after-navigation' });

		await expect(saving).resolves.toBe(true);
		expect(state.documentId).toBe('created-after-navigation');
		expect(onDocumentCreated).not.toHaveBeenCalled();
		expect(state.saveStatus.value).toBe('idle');
	});

	it('does not report a persistence failure when the creation callback throws', async () => {
		const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {});
		const state = newState({
			documentId: null,
			onDocumentCreated: () => {
				throw new Error('history unavailable');
			}
		});

		await expect(state.save()).resolves.toBe(true);
		expect(state.saveStatus.value).toBe('saved');
		expect(consoleError).toHaveBeenCalledOnce();
	});
});
