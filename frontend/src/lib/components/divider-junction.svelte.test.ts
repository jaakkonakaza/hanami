import { describe, expect, it, vi } from 'vitest';
import { DividerJunction } from './divider-junction.svelte';

describe('DividerJunction', () => {
	it('isolates registrations and hover state between workspaces', () => {
		const first = new DividerJunction();
		const second = new DividerJunction();
		const columns = {
			setFromClientX: vi.fn(),
			persist: vi.fn(),
			reset: vi.fn()
		};
		const unregister = first.registerColumns(columns);
		first.hot = true;

		expect(first.columns).toBe(columns);
		expect(first.hot).toBe(true);
		expect(second.columns).toBeNull();
		expect(second.hot).toBe(false);

		unregister();
		expect(first.columns).toBeNull();
		expect(first.hot).toBe(false);
	});

	it('clears hot state when the active row registration is removed', () => {
		const junction = new DividerJunction();
		const unregister = junction.registerRows({
			setFromClientY: vi.fn(),
			persist: vi.fn(),
			reset: vi.fn(),
			junctionY: () => 0
		});
		junction.hot = true;

		unregister();

		expect(junction.rows).toBeNull();
		expect(junction.hot).toBe(false);
	});
});
