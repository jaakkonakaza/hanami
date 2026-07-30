<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import IntegrationFields from './IntegrationFields.svelte';

	const { Story } = defineMeta({
		title: 'Course/Integration fields',
		component: IntegrationFields,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Configured" asChild>
	<div class="grid w-[34rem] max-w-[90vw] gap-4">
		<IntegrationFields
			idPrefix="configured"
			courseConfigUrl="https://plus.cs.aalto.fi/course/config.json"
			courseConfigUrlError=""
			ltiLoginUrl="https://hanami.example.test/lti/login"
			docsUrl="https://docs.hanami.example.test"
			onCourseConfigUrlChange={() => undefined}
		/>
	</div>
</Story>

<Story name="Loading integration context" asChild>
	<div class="grid w-[34rem] max-w-[90vw] gap-4">
		<IntegrationFields
			idPrefix="loading"
			courseConfigUrl=""
			courseConfigUrlError=""
			ltiLoginUrl={null}
			docsUrl="https://docs.hanami.example.test"
			loading
			disabled
			onCourseConfigUrlChange={() => undefined}
		/>
	</div>
</Story>

<Story name="Not configured without docs origin" asChild>
	<div class="grid w-[34rem] max-w-[90vw] gap-4">
		<IntegrationFields
			idPrefix="unconfigured"
			courseConfigUrl=""
			courseConfigUrlError=""
			ltiLoginUrl={null}
			onCourseConfigUrlChange={() => undefined}
		/>
	</div>
</Story>

<Story name="Validation error" asChild>
	<div class="grid w-[34rem] max-w-[90vw] gap-4">
		<IntegrationFields
			idPrefix="invalid"
			courseConfigUrl="not-a-url"
			courseConfigUrlError="Enter a valid HTTPS URL."
			ltiLoginUrl={null}
			docsUrl="https://docs.hanami.example.test/"
			onCourseConfigUrlChange={() => undefined}
		/>
	</div>
</Story>
