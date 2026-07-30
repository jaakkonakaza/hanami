import { error, redirect } from '@sveltejs/kit';

export async function load(event) {
	const { course } = await event.parent();
	if (!course) error(404, 'Course not found');
	if (course.role !== 'STUDENT') redirect(303, `/${course.slug}/code-questions`);
	return { course };
}
