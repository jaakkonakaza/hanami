import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
// Positioning and visibility need the real utility classes, which the app
// normally loads through the root layout.
import AppMenuTestHost from './appmenu-test-host.svelte';

const trigger = () => page.getByRole('button', { name: 'Open menu' });
const menuEl = () => document.querySelector<HTMLElement>('[role="menu"]');
const openState = () => page.getByTestId('open-state');

test('opens on trigger click and closes on outside click', async () => {
	await render(AppMenuTestHost);

	await trigger().click();
	await expect.element(openState()).toHaveTextContent('open');
	expect(menuEl()).not.toBeNull();
	await expect.element(page.getByRole('menuitem', { name: 'First action' })).toBeVisible();

	await page.getByRole('button', { name: 'Outside' }).click();
	await expect.element(openState()).toHaveTextContent('closed');
	// Zag keeps the closed content mounted but hides it.
	await vi.waitFor(() => {
		const menu = menuEl();
		expect(menu === null || !menu.checkVisibility()).toBe(true);
	});
});

test('closes on Escape and returns focus to the trigger', async () => {
	await render(AppMenuTestHost);

	await trigger().click();
	await expect.element(openState()).toHaveTextContent('open');

	await userEvent.keyboard('{Escape}');
	await expect.element(openState()).toHaveTextContent('closed');
	await vi.waitFor(() => {
		expect(document.activeElement).toBe(trigger().element());
	});
});

test('selecting a menuitem fires its action and closes the menu', async () => {
	const onpick = vi.fn();
	await render(AppMenuTestHost, { props: { onpick } });

	await trigger().click();
	await page.getByRole('menuitem', { name: 'Second action' }).click();

	expect(onpick).toHaveBeenCalledWith('second');
	await expect.element(openState()).toHaveTextContent('closed');
});

test('selecting a link menuitem closes the menu (the navigation case)', async () => {
	const onpick = vi.fn();
	await render(AppMenuTestHost, { props: { onpick } });

	await trigger().click();
	await page.getByRole('menuitem', { name: 'Link action' }).click();

	expect(onpick).toHaveBeenCalledWith('link');
	await expect.element(openState()).toHaveTextContent('closed');
});

test('closeOnSelect=false keeps the menu open after a menuitem click', async () => {
	const onpick = vi.fn();
	await render(AppMenuTestHost, { props: { onpick, closeOnSelect: false } });

	await trigger().click();
	await page.getByRole('menuitem', { name: 'First action' }).click();

	expect(onpick).toHaveBeenCalledWith('first');
	await expect.element(openState()).toHaveTextContent('open');
});

test('non-menu content renders without menu semantics and stays open on click', async () => {
	const onpick = vi.fn();
	await render(AppMenuTestHost, { props: { onpick, menu: false } });

	await trigger().click();
	expect(menuEl()).toBeNull();
	await page.getByRole('button', { name: 'Custom content' }).click();

	expect(onpick).toHaveBeenCalledWith('custom');
	await expect.element(openState()).toHaveTextContent('open');
});

test('ArrowUp/ArrowDown/Home/End rove focus across menuitems with wrap-around', async () => {
	await render(AppMenuTestHost);

	await trigger().click();
	const items = ['First action', 'Second action', 'Link action'].map(
		(name) => page.getByRole('menuitem', { name }).element() as HTMLElement
	);
	// The popover auto-focuses the first focusable element on open.
	await vi.waitFor(() => expect(document.activeElement).toBe(items[0]));

	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toBe(items[1]);
	await userEvent.keyboard('{End}');
	expect(document.activeElement).toBe(items[2]);
	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toBe(items[0]);
	await userEvent.keyboard('{ArrowUp}');
	expect(document.activeElement).toBe(items[2]);
	await userEvent.keyboard('{Home}');
	expect(document.activeElement).toBe(items[0]);
});

test('keyboard navigation skips disabled menuitems', async () => {
	await render(AppMenuTestHost, { props: { disabledSecond: true } });

	await trigger().click();
	const first = page.getByRole('menuitem', { name: 'First action' }).element() as HTMLElement;
	const link = page.getByRole('menuitem', { name: 'Link action' }).element() as HTMLElement;
	await vi.waitFor(() => expect(document.activeElement).toBe(first));

	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toBe(link);
	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toBe(first);
});

test('disabled link items cannot be focused or activated', async () => {
	const onpick = vi.fn();
	await render(AppMenuTestHost, { props: { disabledLink: true, onpick } });

	await trigger().click();
	const link = page.getByRole('menuitem', { name: 'Link action' }).element() as HTMLAnchorElement;
	expect(link.getAttribute('aria-disabled')).toBe('true');
	expect(link.tabIndex).toBe(-1);

	link.click();
	expect(onpick).not.toHaveBeenCalled();
	await expect.element(openState()).toHaveTextContent('open');
});
