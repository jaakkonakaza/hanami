export interface DigitSelectOptions {
	/** Reactive row count. Typed row numbers are one-based. */
	count: () => number;
	/** Receives the zero-based index selected by the typed row number. */
	onSelect: (index: number) => void;
	timeoutMs?: number;
}

/**
 * Number-key selection for lists. Digits entered within the timeout form one
 * row number; an invalid continuation starts a new number.
 */
export class DigitSelect {
	#options: DigitSelectOptions;
	#buffer = '';
	#timer: ReturnType<typeof setTimeout> | undefined;

	constructor(options: DigitSelectOptions) {
		this.#options = options;
	}

	press(key: string): boolean {
		if (!/^[0-9]$/.test(key)) return false;
		const count = this.#options.count();
		const extended = Number.parseInt(this.#buffer + key, 10);
		if (extended >= 1 && extended <= count) {
			this.#buffer += key;
			this.#options.onSelect(extended - 1);
		} else {
			const fresh = Number.parseInt(key, 10);
			this.#buffer = fresh >= 1 && fresh <= count ? key : '';
			if (this.#buffer) this.#options.onSelect(fresh - 1);
		}
		clearTimeout(this.#timer);
		if (this.#buffer) {
			this.#timer = setTimeout(() => (this.#buffer = ''), this.#options.timeoutMs ?? 800);
		}
		return true;
	}

	dispose(): void {
		clearTimeout(this.#timer);
		this.#timer = undefined;
		this.#buffer = '';
	}
}

export interface ListNavigationOptions {
	count: () => number;
	/** DOM ID used for scrolling and `aria-activedescendant`. */
	optionId: (index: number) => string;
	onSelect: (index: number) => void;
	onActiveChange?: (index: number) => void;
}

/**
 * Keyboard navigation for a list controlled by a text input. Handles arrow,
 * Home, End, and Enter keys while keeping the active row visible.
 */
export class ListNavigation {
	#options: ListNavigationOptions;
	#index = $state(0);

	constructor(options: ListNavigationOptions) {
		this.#options = options;
	}

	/** Clamped active index, or -1 for an empty list. */
	get activeIndex(): number {
		const count = this.#options.count();
		return count === 0 ? -1 : Math.min(this.#index, count - 1);
	}

	get activeId(): string | undefined {
		const index = this.activeIndex;
		return index === -1 ? undefined : this.#options.optionId(index);
	}

	setActive(index: number) {
		this.#index = Math.max(0, index);
	}

	reset(index = 0) {
		this.#index = Math.max(0, index);
	}

	#moveTo(index: number) {
		const count = this.#options.count();
		if (count === 0) return;
		this.#index = Math.max(0, Math.min(index, count - 1));
		this.#options.onActiveChange?.(this.#index);
		if (typeof document !== 'undefined') {
			document
				.getElementById(this.#options.optionId(this.#index))
				?.scrollIntoView({ block: 'nearest' });
		}
	}

	onkeydown = (event: { key: string; preventDefault: () => void }) => {
		if (event.key === 'ArrowDown') {
			event.preventDefault();
			this.#moveTo(this.activeIndex + 1);
		} else if (event.key === 'ArrowUp') {
			event.preventDefault();
			this.#moveTo(this.activeIndex - 1);
		} else if (event.key === 'Home') {
			event.preventDefault();
			this.#moveTo(0);
		} else if (event.key === 'End') {
			event.preventDefault();
			this.#moveTo(this.#options.count() - 1);
		} else if (event.key === 'Enter') {
			const index = this.activeIndex;
			if (index === -1) return;
			event.preventDefault();
			this.#options.onSelect(index);
		}
	};
}
