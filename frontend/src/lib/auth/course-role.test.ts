import { describe, expect, it } from 'vitest';
import {
	COURSE_ROUTE_ROLES,
	canEditGradingQueue,
	canOpenRoute,
	meetsRole,
	minimumRoleFor,
	type CourseRole
} from './course-role';

describe('meetsRole', () => {
	it('compares by rank, so a higher role satisfies a lower requirement', () => {
		expect(meetsRole('TEACHER', 'ASSISTANT')).toBe(true);
		expect(meetsRole('ASSISTANT', 'ASSISTANT')).toBe(true);
		expect(meetsRole('ASSISTANT', 'STUDENT')).toBe(true);
	});

	it('refuses a role below the requirement', () => {
		expect(meetsRole('STUDENT', 'ASSISTANT')).toBe(false);
		expect(meetsRole('ASSISTANT', 'TEACHER')).toBe(false);
	});
});

describe('COURSE_ROUTE_ROLES', () => {
	it('lets assistants reach the grading queue, which the backend accepts them on', () => {
		// The defect this pins: an equality gate on TEACHER locked assistants out of the queue that
		// is their own workspace, while every endpoint behind it accepts ASSISTANT.
		expect(
			canOpenRoute({ role: 'ASSISTANT' }, '/[courseCode=courseCode]/grading/submissions')
		).toBe(true);
		expect(canOpenRoute({ role: 'TEACHER' }, '/[courseCode=courseCode]/grading/submissions')).toBe(
			true
		);
		expect(canOpenRoute({ role: 'STUDENT' }, '/[courseCode=courseCode]/grading/submissions')).toBe(
			false
		);
	});

	it('keeps the submission archive download at the assistant floor the backend enforces', () => {
		const archive =
			'/[courseCode=courseCode]/grading/[exerciseId=id]/submissions/[submissionId=id]/archive';
		expect(minimumRoleFor(archive)).toBe('ASSISTANT');
		expect(canOpenRoute({ role: 'STUDENT' }, archive)).toBe(false);
	});

	it('keeps course settings to teachers', () => {
		expect(canOpenRoute({ role: 'ASSISTANT' }, '/[courseCode=courseCode]/settings')).toBe(false);
		expect(canOpenRoute({ role: 'TEACHER' }, '/[courseCode=courseCode]/settings')).toBe(true);
	});

	it('treats an unknown route and a signed-out viewer as closed', () => {
		expect(minimumRoleFor('/[courseCode=courseCode]/invented')).toBeUndefined();
		expect(canOpenRoute({ role: 'TEACHER' }, '/[courseCode=courseCode]/invented')).toBe(false);
		expect(canOpenRoute(null, '/[courseCode=courseCode]/grading')).toBe(false);
	});

	it('declares only known roles, so the student floor is real', () => {
		const known = new Set<CourseRole>(['STUDENT', 'ASSISTANT', 'TEACHER']);
		const declared = Object.values(COURSE_ROUTE_ROLES);
		expect(declared.filter((role) => !known.has(role))).toEqual([]);
		// A student can open something, or the floor is not a floor.
		expect(declared).toContain('STUDENT');
	});

	it('opens a route to every role at or above its minimum', () => {
		for (const [routeId, minimum] of Object.entries(COURSE_ROUTE_ROLES)) {
			for (const role of ['STUDENT', 'ASSISTANT', 'TEACHER'] as CourseRole[]) {
				expect(canOpenRoute({ role }, routeId), `${role} on ${routeId}`).toBe(
					meetsRole(role, minimum)
				);
			}
		}
	});
});

describe('canEditGradingQueue', () => {
	it('lets only teachers act on the queue, while assistants may still read it', () => {
		expect(canEditGradingQueue({ role: 'TEACHER' })).toBe(true);
		expect(canEditGradingQueue({ role: 'ASSISTANT' })).toBe(false);
		expect(canEditGradingQueue(null)).toBe(false);
		expect(canEditGradingQueue(undefined)).toBe(false);
	});
});
