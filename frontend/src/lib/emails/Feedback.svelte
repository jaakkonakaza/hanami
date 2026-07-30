<script lang="ts">
	import { Html, Head, Body, Preview } from '@better-svelte-email/components';
	import type { RenderedEmailItem } from './types';
	import FeedbackContent from './FeedbackContent.svelte';

	let {
		title = 'Feedback',
		items = [] as RenderedEmailItem[],
		reviewUrl = '',
		graderName = '',
		replyToEmail = ''
	} = $props();
</script>

<Html>
	<Head>
		<meta name="color-scheme" content="light dark" />
		<meta name="supported-color-schemes" content="light dark" />
	</Head>
	<!-- Each text element repeats font-sans because Outlook ignores inherited body fonts. -->
	<Body class="bg-surface-50 font-sans dark:bg-surface-950">
		<Preview preview={title} />
		<FeedbackContent {title} {items} {reviewUrl} {graderName} {replyToEmail} />
	</Body>
</Html>
