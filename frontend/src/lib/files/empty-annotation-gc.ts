export class EmptyAnnotationGc {
	readonly #suppressed = new Set<string>();
	readonly #openMenus = new Set<string>();
	readonly #cancellations = new Set<() => void>();

	suppress(id: string): void {
		this.#suppressed.add(id);
	}

	release(id: string): void {
		this.#suppressed.delete(id);
	}

	isSuppressed(id: string): boolean {
		return this.#suppressed.has(id);
	}

	setMenuOpen(id: string, open: boolean): void {
		if (open) this.#openMenus.add(id);
		else this.#openMenus.delete(id);
	}

	isMenuOpen(id: string): boolean {
		return this.#openMenus.has(id);
	}

	track(cancel: () => void): void {
		this.#cancellations.add(cancel);
	}

	untrack(cancel: () => void): void {
		this.#cancellations.delete(cancel);
	}

	clear(id: string): void {
		this.release(id);
		this.#openMenus.delete(id);
	}

	dispose(): void {
		this.#cancellations.forEach((cancel) => cancel());
		this.#cancellations.clear();
	}
}
