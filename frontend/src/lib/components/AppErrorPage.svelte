<script lang="ts">
	import ArrowLeftIcon from '@lucide/svelte/icons/arrow-left';
	import RefreshCwIcon from '@lucide/svelte/icons/refresh-cw';
	import annotationMark from '$lib/assets/hanami-annotation-mark.svg';
	import { m } from '$lib/paraglide/messages';
	import { btnPrimary } from '$lib/utils/tailwind';

	let {
		status,
		heading,
		message,
		fallbackMessage,
		backHref,
		backLabel,
		requestId,
		retry = status >= 500,
		element = 'div'
	}: {
		status: number;
		heading: string;
		message?: string;
		fallbackMessage: string;
		backHref: string;
		backLabel: string;
		requestId?: string;
		retry?: boolean;
		element?: 'div' | 'main';
	} = $props();

	const detail = $derived(
		message && message !== 'Internal Error' && message !== 'Not Found' ? message : fallbackMessage
	);
</script>

{#snippet mutedCodeLine(
	line: number,
	kind: 'resolve' | 'branch' | 'recover' | 'close',
	distant = false
)}
	<div
		aria-hidden="true"
		class={[
			'col-span-full grid h-8 grid-cols-subgrid font-mono text-xs text-surface-500 select-none forced-colors:hidden',
			distant ? 'opacity-30' : 'opacity-50'
		]}
	>
		<div
			class="col-start-1 flex items-center justify-end border-r border-surface-300-700 px-2 md:px-6"
		>
			{line}
		</div>
		<div class="col-start-2 min-w-0 overflow-hidden px-5 md:px-8">
			<div class="flex h-full min-w-max items-center whitespace-pre">
				{#if kind === 'resolve'}
					<span class="text-secondary-700-300">const</span>
					<span>&nbsp;route&nbsp;=&nbsp;</span>
					<span class="text-tertiary-700-300">await</span>
					<span>&nbsp;resolve(request);</span>
				{:else if kind === 'branch'}
					<span class="pl-4 text-secondary-700-300">if</span>
					<span>&nbsp;(!route.ok)&nbsp;&#123;</span>
				{:else if kind === 'recover'}
					<span class="pl-8 text-secondary-700-300">return</span>
					<span>&nbsp;recover();</span>
				{:else}
					<span class="pl-4">&#125;</span>
				{/if}
			</div>
		</div>
	</div>
{/snippet}

<svelte:element
	this={element}
	class={[
		'relative isolate grid overflow-hidden bg-surface-50 dark:bg-surface-950',
		element === 'main' ? 'min-h-svh' : 'min-h-full'
	]}
>
	<div
		class="grid min-w-0 grid-cols-[3.5rem_minmax(0,1fr)] content-center py-10 md:grid-cols-[minmax(8rem,1fr)_minmax(0,42rem)_minmax(3rem,1fr)] md:py-14"
	>
		{@render mutedCodeLine(status - 2, 'resolve', true)}
		{@render mutedCodeLine(status - 1, 'branch')}

		<div
			class="col-span-full grid grid-cols-subgrid border-y border-surface-300-700 bg-primary-100 dark:bg-primary-950"
		>
			<div
				aria-hidden="true"
				class="col-start-1 flex min-w-0 items-center justify-end border-r border-primary-200-800 px-2 py-5 font-mono text-2xl leading-none font-normal tracking-[-0.06em] text-surface-700-300 select-none md:px-6 md:py-7 md:text-[clamp(3rem,6vw,5rem)] forced-colors:hidden"
			>
				{status}
			</div>
			<div class="col-start-2 flex min-w-0 items-start gap-3 px-5 py-5 md:px-8 md:py-7">
				<img
					src={annotationMark}
					alt=""
					aria-hidden="true"
					width="11"
					height="10"
					class="mt-1.5 h-5 w-auto shrink-0 md:h-6 forced-colors:hidden"
				/>
				<div class="min-w-0">
					<p class="sr-only">{m.error_status_label({ status })}</p>
					<svelte:element
						this={element === 'main' ? 'h1' : 'h2'}
						class="text-[clamp(2rem,5vw,3.5rem)] leading-[1.02] font-medium tracking-[-0.035em] text-surface-950-50"
					>
						{heading}
					</svelte:element>
				</div>
			</div>
		</div>

		{@render mutedCodeLine(status + 1, 'recover')}
		{@render mutedCodeLine(status + 2, 'close', true)}

		<div class="col-span-full grid grid-cols-subgrid">
			<div
				aria-hidden="true"
				class="col-start-1 border-r border-surface-300-700 opacity-30 forced-colors:hidden"
			></div>

			<section class="col-start-2 min-w-0 px-5 pt-7 pb-4 md:px-8 md:pt-8 md:pb-6">
				<p class="max-w-[54ch] text-base leading-relaxed text-surface-600-400">{detail}</p>

				<div class="mt-7 flex flex-col gap-2 min-[480px]:flex-row">
					{#if retry}
						<button
							type="button"
							onclick={() => window.location.reload()}
							class={[btnPrimary, 'h-11 w-full justify-center gap-2 rounded-lg min-[480px]:w-auto']}
						>
							<RefreshCwIcon class="size-4" aria-hidden="true" />
							{m.common_retry()}
						</button>
						<a
							href={backHref}
							class="btn h-11 w-full justify-center gap-2 rounded-lg preset-tonal min-[480px]:w-auto"
						>
							<ArrowLeftIcon class="size-4" aria-hidden="true" />
							{backLabel}
						</a>
					{:else}
						<a
							href={backHref}
							class={[btnPrimary, 'h-11 w-full justify-center gap-2 rounded-lg min-[480px]:w-auto']}
						>
							<ArrowLeftIcon class="size-4" aria-hidden="true" />
							{backLabel}
						</a>
					{/if}
				</div>

				{#if requestId}
					<p class="mt-7 font-mono text-xs leading-relaxed break-all text-surface-500 opacity-70">
						{m.error_request_id({ requestId })}
					</p>
				{/if}
			</section>
		</div>
	</div>
</svelte:element>
