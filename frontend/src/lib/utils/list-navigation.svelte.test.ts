import { describe, expect, test, vi } from 'vitest';
import { DigitSelect, ListNavigation } from './list-navigation.svelte';

function setup(items: () => string[]) {
	const onSelect = vi.fn();
	const onActiveChange = vi.fn();
	const nav = new ListNavigation({
		count: () => items().length,
		optionId: (index) => `option-${index}`,
		onSelect,
		onActiveChange
	});
	return { nav, onSelect, onActiveChange };
}

const key = (key: string) => ({ key, preventDefault: vi.fn() });

describe('ListNavigation', () => {
	test('arrows move the active row and clamp at both ends', () => {
		const { nav, onActiveChange } = setup(() => ['a', 'b', 'c']);
		expect(nav.activeIndex).toBe(0);

		nav.onkeydown(key('ArrowDown'));
		expect(nav.activeIndex).toBe(1);
		expect(onActiveChange).toHaveBeenLastCalledWith(1);

		nav.onkeydown(key('ArrowDown'));
		nav.onkeydown(key('ArrowDown'));
		expect(nav.activeIndex).toBe(2);

		nav.onkeydown(key('ArrowUp'));
		nav.onkeydown(key('ArrowUp'));
		nav.onkeydown(key('ArrowUp'));
		expect(nav.activeIndex).toBe(0);
	});

	test('Home and End jump to the edges', () => {
		const { nav } = setup(() => ['a', 'b', 'c', 'd']);
		nav.onkeydown(key('End'));
		expect(nav.activeIndex).toBe(3);
		nav.onkeydown(key('Home'));
		expect(nav.activeIndex).toBe(0);
	});

	test('Enter selects the active row and prevents the default', () => {
		const { nav, onSelect } = setup(() => ['a', 'b']);
		nav.onkeydown(key('ArrowDown'));
		const enter = key('Enter');
		nav.onkeydown(enter);
		expect(onSelect).toHaveBeenCalledWith(1);
		expect(enter.preventDefault).toHaveBeenCalled();
	});

	test('does nothing on an empty list', () => {
		const { nav, onSelect } = setup(() => []);
		expect(nav.activeIndex).toBe(-1);
		expect(nav.activeId).toBeUndefined();
		nav.onkeydown(key('ArrowDown'));
		expect(nav.activeIndex).toBe(-1);
		const enter = key('Enter');
		nav.onkeydown(enter);
		expect(onSelect).not.toHaveBeenCalled();
		expect(enter.preventDefault).not.toHaveBeenCalled();
	});

	test('clamps when the item count shrinks and exposes the row id', () => {
		const items = ['a', 'b', 'c'];
		const { nav } = setup(() => items);
		nav.onkeydown(key('End'));
		expect(nav.activeId).toBe('option-2');
		items.splice(1);
		expect(nav.activeIndex).toBe(0);
		expect(nav.activeId).toBe('option-0');
	});

	test('other keys pass through untouched', () => {
		const { nav } = setup(() => ['a']);
		const letter = key('x');
		nav.onkeydown(letter);
		expect(letter.preventDefault).not.toHaveBeenCalled();
		expect(nav.activeIndex).toBe(0);
	});

	test('reset and setActive move the active row without selecting', () => {
		const { nav, onSelect } = setup(() => ['a', 'b', 'c']);
		nav.setActive(2);
		expect(nav.activeIndex).toBe(2);
		nav.reset();
		expect(nav.activeIndex).toBe(0);
		expect(onSelect).not.toHaveBeenCalled();
	});
});

describe('DigitSelect', () => {
	function setupDigits(count: number) {
		const onSelect = vi.fn();
		const digits = new DigitSelect({ count: () => count, onSelect });
		return { digits, onSelect };
	}

	test('a single digit selects that row, 1-based', () => {
		const { digits, onSelect } = setupDigits(5);
		expect(digits.press('3')).toBe(true);
		expect(onSelect).toHaveBeenLastCalledWith(2);
	});

	test('digits accumulate into multi-digit numbers within the timeout', () => {
		vi.useFakeTimers();
		const { digits, onSelect } = setupDigits(15);
		digits.press('1');
		expect(onSelect).toHaveBeenLastCalledWith(0);
		digits.press('1');
		expect(onSelect).toHaveBeenLastCalledWith(10);
		digits.press('5');
		expect(onSelect).toHaveBeenLastCalledWith(4);
		vi.useRealTimers();
	});

	test('the buffer expires after the timeout', () => {
		vi.useFakeTimers();
		const { digits, onSelect } = setupDigits(15);
		digits.press('1');
		vi.advanceTimersByTime(1000);
		digits.press('2');
		expect(onSelect).toHaveBeenLastCalledWith(1);
		vi.useRealTimers();
	});

	test('dispose cancels the pending buffer timeout', () => {
		vi.useFakeTimers();
		const { digits, onSelect } = setupDigits(15);
		digits.press('1');
		digits.dispose();
		digits.press('2');
		expect(onSelect).toHaveBeenLastCalledWith(1);
		expect(vi.getTimerCount()).toBe(1);
		digits.dispose();
		expect(vi.getTimerCount()).toBe(0);
		vi.useRealTimers();
	});

	test('zero and out-of-range digits select nothing', () => {
		const { digits, onSelect } = setupDigits(3);
		expect(digits.press('0')).toBe(true);
		expect(digits.press('9')).toBe(true);
		expect(onSelect).not.toHaveBeenCalled();
	});

	test('non-digits are not consumed', () => {
		const { digits, onSelect } = setupDigits(3);
		expect(digits.press('a')).toBe(false);
		expect(digits.press('Enter')).toBe(false);
		expect(onSelect).not.toHaveBeenCalled();
	});
});
