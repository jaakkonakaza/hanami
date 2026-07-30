import { describe, expect, it, vi } from 'vitest';
import { AnnotationNavigationController } from './annotation-navigation.svelte';

describe('AnnotationNavigationController', () => {
	it('completes a focused rail activation when the entry registers after the request', async () => {
		const controller = new AnnotationNavigationController();
		const reveal = vi.fn();
		const focus = vi.fn();

		await controller.revealRailEntry('draft', { focus: true });
		controller.registerRailEntry('draft', { reveal, focus });
		await Promise.resolve();

		expect(reveal).toHaveBeenCalledOnce();
		expect(focus).toHaveBeenCalledOnce();
		expect(controller.selectedId).toBe('draft');
	});

	it('does not complete a stale pending activation', async () => {
		const controller = new AnnotationNavigationController();
		const staleFocus = vi.fn();

		await controller.revealRailEntry('stale', { focus: true });
		await controller.revealRailEntry('current');
		controller.registerRailEntry('stale', { reveal: vi.fn(), focus: staleFocus });
		await Promise.resolve();

		expect(staleFocus).not.toHaveBeenCalled();
		expect(controller.selectedId).toBe('current');
	});

	it('waits for an asynchronous source activator and then reveals the registered source', async () => {
		const controller = new AnnotationNavigationController();
		let release!: () => void;
		const activated = new Promise<void>((resolve) => {
			release = resolve;
		});
		const reveal = vi.fn();
		controller.registerSourceActivator('question', () => activated);

		const navigation = controller.revealSource('question');
		release();
		controller.registerSource('question', { reveal });
		await navigation;

		expect(reveal).toHaveBeenCalledOnce();
		expect(controller.selectedId).toBe('question');
	});
});
