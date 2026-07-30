<script lang="ts">
	import { m } from '$lib/paraglide/messages';
	import CourseIntegrationFields from './IntegrationFields.svelte';
	import SettingsSectionHeading from './SettingsSectionHeading.svelte';
	import { courseSettingsSectionClass } from './course-settings-styles';

	let {
		courseConfigUrl,
		courseConfigUrlError,
		ltiLoginUrl,
		docsUrl,
		onCourseConfigUrlChange
	}: {
		courseConfigUrl: string | null;
		courseConfigUrlError: string;
		ltiLoginUrl: string | null;
		docsUrl: string | null;
		onCourseConfigUrlChange: (value: string) => void;
	} = $props();
</script>

<section class={courseSettingsSectionClass} aria-labelledby="settings-integration">
	<SettingsSectionHeading
		id="settings-integration"
		section="integration"
		title={m.settings_integration_title()}
		intro={m.settings_integration_intro()}
	/>
	<CourseIntegrationFields
		idPrefix="settings"
		{courseConfigUrl}
		{courseConfigUrlError}
		{ltiLoginUrl}
		{docsUrl}
		{onCourseConfigUrlChange}
	/>
</section>
