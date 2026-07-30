import { Renderer } from '@better-svelte-email/server';
import type { Component } from 'svelte';
import { emailColors } from '$lib/emails/palette';
import { restoreDarkMode } from './dark-mode-query';

const renderer = new Renderer({
	tailwindConfig: { theme: { extend: { colors: emailColors } } }
});

/** Svelte's hydration markers, which a mail client will never read. Downlevel-revealed conditional
 *  comments are the one kind that carries markup, so they stay. */
const SSR_MARKER = /<!--(?!\[if\b)[\s\S]*?-->/g;

export async function renderEmail<P extends Record<string, unknown>>(
	component: Component<P>,
	props?: P
): Promise<string> {
	const html = await renderer.render(component, { props });
	return restoreDarkMode(html).replaceAll(SSR_MARKER, '');
}
