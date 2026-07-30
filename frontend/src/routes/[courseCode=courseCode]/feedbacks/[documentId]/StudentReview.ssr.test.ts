import { describe, expect, it } from 'vitest';
import { streamedRegionOf } from '$lib/navigation/streamed-region';
import { render } from 'svelte/server';
import { EMPTY_USER_PREFERENCES, preferenceScope } from '$lib/settings/preferences';
import { helloBest, loadedFilesFor, week } from '$lib/review/test-fixtures';
import { parseFileKey } from '$lib/submissions/model/file-ref';
import DocumentSwitcher from '$lib/review/ui/DocumentSwitcher.svelte';
import StudentReviewSsrHarness from './StudentReviewSsrHarness.svelte';
import { reviewCourse, reviewPageData } from './test-fixtures';

describe('DocumentSwitcher SSR', () => {
	it('shows document state, activity, comment count and the current item', () => {
		const { body } = render(DocumentSwitcher, {
			props: {
				documents: [
					{
						id: 'doc-1',
						studentId: 5,
						student: null,
						title: 'Round 1 feedback',
						commentCount: 4,
						sharedWithStudent: true,
						updatedAtMillis: Date.UTC(2026, 6, 15)
					}
				],
				currentId: 'doc-1',
				currentTitle: 'Round 1 feedback',
				currentShared: true,
				currentUpdatedAtMillis: Date.UTC(2026, 6, 15),
				feedbacksBase: '/test/feedbacks',
				studentId: '5'
			}
		});

		expect(body).toContain('Round 1 feedback');
		expect(body).toContain('New document');
		expect(body).toContain('value="Round 1 feedback"');
		expect(body).toContain('4 comments');
		expect(body).toContain('Published');
		expect(body).toContain('Jul 15, 2026');
	});
});

describe('StudentReview SSR preferences', () => {
	it('renders the preloaded file with the file pane hidden at mobile widths', () => {
		const courseId = 7;
		const scope = preferenceScope('review-tree');
		const weeks = [week()];
		const document = {
			studentId: '123',
			title: 'Feedback',
			blocks: [{ type: 'file' as const, id: 'block-1', ref: parseFileKey(helloBest) }],
			fileAnnotations: {}
		};
		const data = reviewPageData({
			course: reviewCourse(courseId),
			lang: 'en',
			studentId: '123',
			studentNameRegion: streamedRegionOf<string | null>('Test Student'),
			weeksRegion: streamedRegionOf(weeks),
			studentWeeksRegion: streamedRegionOf(weeks),
			documentsRegion: streamedRegionOf({ items: [], nextCursor: null }),
			columnLeftPercent: 20,
			isMac: true,
			preferences: {
				...EMPTY_USER_PREFERENCES,
				filters: {
					[scope]: {
						pane: 'files',
						view: 'assignment',
						sort: 'course',
						hideNoSubmissions: false,
						onlyCommented: false,
						onlyInDocument: true
					}
				}
			}
		});
		const { body } = render(StudentReviewSsrHarness, {
			props: {
				data,
				document,
				documentId: 'document-1',
				filesRegion: streamedRegionOf(
					loadedFilesFor({
						courseId,
						weekId: 1,
						module: 'exercise1',
						exerciseId: 101,
						submissionId: 5002
					})
				)
			}
		});

		expect(body).toContain('code of hello.py@5002');
		expect(body).toContain('id="left-pane"');
		expect(body).toContain('max-md:hidden');
		expect(body).not.toContain('Tree loading');
	});
});
