import { describe, expect, it } from 'vitest';
import { render } from 'svelte/server';
import NewCoursePage from './NewCoursePage.svelte';

describe('NewCoursePage SSR', () => {
	it('shows the available course list and keeps the code editor closed', async () => {
		const { body, head } = await render(NewCoursePage, {
			props: {
				discovery: [
					{
						id: 41,
						name: 'Programming 2026',
						code: 'CS-A1110',
						htmlUrl: 'https://plus.example.test/courses/41',
						configured: false
					},
					{
						id: 42,
						name: 'Data Structures 2026',
						code: 'CS-A1140',
						htmlUrl: 'https://plus.example.test/courses/42',
						configured: false
					}
				],
				configuredCourses: []
			}
		});

		expect(head).toContain('New course');
		expect(body).toContain('Programming 2026');
		expect(body).toContain('Data Structures 2026');
		expect(body).not.toContain('aria-busy="true"');
		expect(body).not.toContain('Graders CSV');
		expect(body).not.toContain('aria-label="Code editor"');
		expect(body).not.toContain('Display name');
		expect(body).not.toContain('Create');
	});
});
