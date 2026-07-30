import { describe, expect, it } from 'vitest';
import { flushSync } from 'svelte';
import { Autosaver } from './autosaver.svelte';

// attach() drives its watcher through $effect, which the unit project's node
// (SSR) build compiles away, so these live in the browser project.

const attachInRoot = (autosaver: Autosaver, options: Parameters<Autosaver['attach']>[0]) => {
	const teardown = $effect.root(() => autosaver.attach(options));
	flushSync();
	return teardown;
};

describe('Autosaver attach', () => {
	it('fires onChange on every fingerprint change after seeding the baseline', () => {
		const autosaver = new Autosaver(1500);
		let fingerprint = $state('a');
		let changes = 0;
		const teardown = attachInRoot(autosaver, {
			fingerprint: () => fingerprint,
			onChange: () => changes++
		});
		expect(changes).toBe(0);

		fingerprint = 'b';
		flushSync();
		expect(changes).toBe(1);

		fingerprint = 'c';
		flushSync();
		expect(changes).toBe(2);
		teardown();
	});

	it('never seeds a baseline while disabled', () => {
		const autosaver = new Autosaver(1500);
		let fingerprint = $state('a');
		let changes = 0;
		const teardown = attachInRoot(autosaver, {
			enabled: () => false,
			fingerprint: () => fingerprint,
			onChange: () => changes++
		});
		fingerprint = 'b';
		flushSync();
		fingerprint = 'c';
		flushSync();
		expect(changes).toBe(0);
		teardown();
	});

	it('does not fire a spurious onChange on the enabling flush', () => {
		const autosaver = new Autosaver(1500);
		let enabled = $state(false);
		let fingerprint = $state('a');
		let changes = 0;
		const teardown = attachInRoot(autosaver, {
			enabled: () => enabled,
			fingerprint: () => fingerprint,
			onChange: () => changes++
		});
		fingerprint = 'b';
		flushSync();
		enabled = true;
		flushSync();
		expect(changes).toBe(0);

		fingerprint = 'c';
		flushSync();
		expect(changes).toBe(1);
		teardown();
	});
});
