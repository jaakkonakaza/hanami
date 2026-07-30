<script lang="ts">
	import { untrack } from 'svelte';

	let { courseId }: { courseId: number } = $props();
	const mountedCourseId = untrack(() => courseId);
</script>

<p>Mounted course {mountedCourseId}</p>
