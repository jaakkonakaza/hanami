import { describe, expect, it } from 'vitest';
import { render } from 'svelte/server';
import type { WorkspaceNavbarViewModel } from '$lib/navbar/workspace-navbar';
import GradingSubmissionsNavbarContent from './GradingSubmissionsNavbarContent.svelte';

type GradingSubmissionsNavbarViewModel = Extract<
	WorkspaceNavbarViewModel,
	{ kind: 'grading-submissions' }
>;

function navbarData(
	overrides: Partial<GradingSubmissionsNavbarViewModel> = {}
): GradingSubmissionsNavbarViewModel {
	return {
		kind: 'grading-submissions',
		slug: 'test-course',
		exerciseId: 22,
		readyCount: 3,
		autoAssignDisabled: false,
		sendDisabled: false,
		sendingAll: false,
		readOnly: false,
		options: [
			{ value: '18', label: 'Python data pipeline' },
			{ value: '22', label: 'Scala workflow' }
		],
		...overrides
	};
}

describe('GradingSubmissionsNavbarContent SSR', () => {
	it('renders the grading assignment picker with its selected option', async () => {
		const actions = (
			await render(GradingSubmissionsNavbarContent, {
				props: { data: navbarData(), controller: null, part: 'actions' }
			})
		).body;

		expect(actions).toContain('data-grading-submissions-navbar');
		expect(actions).toContain('Scala workflow');
		expect(actions).toContain('Python data pipeline');
		expect(actions).toContain('value="Scala workflow"');
	});

	it('renders the grading queue action count before hydration', async () => {
		const tools = (
			await render(GradingSubmissionsNavbarContent, {
				props: { data: navbarData(), controller: null, part: 'tools' }
			})
		).body;

		expect(tools).toContain('Send 3 ready assessments to A+');
		expect(tools).toContain('>3<');
	});
});
