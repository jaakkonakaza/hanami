<script lang="ts">
	import StaffFeedbackWorkspace from '$lib/feedback/ui/StaffFeedbackWorkspace.svelte';
	import type { StaffFeedbackCourse, StaffFeedbackData } from '$lib/feedback/model/staff-feedbacks';
	import type { StaffFeedbackServices } from '$lib/feedback/model/staff-feedback-services';
	import {
		deleteStudentDocument,
		getStudentPoints,
		newestDocumentId,
		searchStudents
	} from '$lib/feedback/students.remote';
	import { loadDocumentPage } from '$lib/documents/document-pages.remote';
	import { refreshRemoteQuery } from '$lib/query/remote-query';
	import { coursePreferenceScope } from '$lib/settings/preferences';
	import { saveFilterPreferences } from '$lib/settings/save-preferences';
	import { untrack } from 'svelte';

	let {
		course,
		staff,
		rosterPending = false
	}: {
		course: StaffFeedbackCourse;
		staff?: StaffFeedbackData | null;
		rosterPending?: boolean;
	} = $props();
	const courseId = untrack(() => course.id);
	const filterPreferenceScope = coursePreferenceScope('feedbacks', courseId);
	const services: StaffFeedbackServices = {
		searchStudents: (input) => refreshRemoteQuery(searchStudents(input)),
		loadStudentPoints: (input) => refreshRemoteQuery(getStudentPoints(input)),
		loadDocuments: (input) => refreshRemoteQuery(loadDocumentPage(input)),
		deleteDocument: (input) =>
			deleteStudentDocument(input).updates(
				newestDocumentId({ courseId, studentId: input.studentId })
			),
		saveFilterTags: (tags) => saveFilterPreferences(filterPreferenceScope, { tags })
	};
</script>

<StaffFeedbackWorkspace {course} {staff} {services} {rosterPending} />
