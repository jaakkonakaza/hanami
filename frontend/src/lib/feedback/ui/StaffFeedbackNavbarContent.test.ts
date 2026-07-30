import { describe, expect, it } from 'vitest';
import { render } from 'svelte/server';
import type { WorkspaceNavbarViewModel } from '$lib/navbar/workspace-navbar';
import StaffFeedbackNavbarContent from './StaffFeedbackNavbarContent.svelte';

type StaffFeedbackNavbarViewModel = Extract<WorkspaceNavbarViewModel, { kind: 'staff-feedback' }>;

const pendingStudent: StaffFeedbackNavbarViewModel = {
	kind: 'staff-feedback',
	selectedStudentId: 7
};

describe('StaffFeedbackNavbarContent SSR', () => {
	it.each(['actions', 'mobile-title'] as const)(
		'gives the pending student clear control an accessible name in %s',
		async (part) => {
			const html = (
				await render(StaffFeedbackNavbarContent, {
					props: { data: pendingStudent, controller: null, part }
				})
			).body;

			expect(html).toContain('aria-label="Clear"');
			expect(html).toContain('title="Clear"');
			expect(html).toContain('aria-hidden="true"');
		}
	);
});
