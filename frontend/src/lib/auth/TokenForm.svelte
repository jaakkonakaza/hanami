<script lang="ts">
	import { goto, invalidateAll } from '$app/navigation';
	import ExternalLinkIcon from '@lucide/svelte/icons/external-link';
	import { m } from '$lib/paraglide/messages';
	import { btnPrimary, cn } from '$lib/utils/tailwind';
	import { parseSigninSuccess } from './signin-response';

	let {
		ltiFailed = false,
		aplusUrl = null,
		onsessionchanged
	}: {
		ltiFailed?: boolean;
		aplusUrl?: string | null;
		onsessionchanged?: () => void;
	} = $props();

	let token = $state('');
	let submitting = $state(false);
	let failed = $state(false);
	let unavailable = $state(false);

	async function submit(event: SubmitEvent) {
		event.preventDefault();
		if (!token.trim() || submitting) return;
		submitting = true;
		failed = false;
		unavailable = false;
		try {
			const response = await fetch('/auth/token', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ token: token.trim() })
			});
			if (response.ok) {
				const result = await parseSigninSuccess(response);
				token = '';
				onsessionchanged?.();
				if (result.redirect) {
					await goto(result.redirect, { invalidateAll: true });
				} else {
					await invalidateAll();
				}
			} else {
				unavailable = response.status >= 500;
				failed = !unavailable;
			}
		} catch {
			unavailable = true;
			failed = false;
		} finally {
			submitting = false;
		}
	}
</script>

<form onsubmit={submit} class="space-y-4">
	{#if aplusUrl}
		<a
			href="{aplusUrl}/accounts/accounts/"
			target="_blank"
			rel="noopener noreferrer"
			tabindex={0}
			class="inline-flex items-center gap-1 text-sm font-medium text-primary-950 underline dark:text-primary-300"
		>
			{m.token_get_from_aplus()}
			<ExternalLinkIcon class="size-3.5" />
		</a>
	{/if}
	{#if ltiFailed}
		<p class="text-sm text-warning-950 dark:text-warning-300">{m.token_lti_failed()}</p>
	{/if}
	<input
		type="password"
		bind:value={token}
		{@attach (node) => node.focus()}
		placeholder={m.token_placeholder()}
		aria-label={m.token_input_label()}
		aria-invalid={failed || unavailable}
		aria-describedby={failed || unavailable ? 'token-error' : undefined}
		autocomplete="off"
		class="input bg-surface-50-950 px-3 py-2"
	/>
	{#if failed}
		<p id="token-error" class="text-sm text-error-700">{m.token_rejected()}</p>
	{/if}
	{#if unavailable}
		<p id="token-error" class="text-sm text-error-700">{m.token_unavailable()}</p>
	{/if}
	<button type="submit" disabled={submitting || !token.trim()} class={cn(btnPrimary, 'w-full')}>
		{submitting ? m.token_checking() : m.token_continue()}
	</button>
</form>
