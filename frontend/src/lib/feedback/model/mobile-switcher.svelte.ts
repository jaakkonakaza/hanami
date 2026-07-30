export class MobileSwitcherState {
	offset = $state(0);
	#lastY = 0;
	#direction = 0;

	reset(scrollY: number): void {
		this.offset = 0;
		this.#lastY = scrollY;
		this.#direction = 0;
	}

	scroll(scrollTop: number, maxScroll: number, height: number, desktop: boolean): boolean {
		const y = Math.max(0, Math.min(scrollTop, maxScroll));
		const delta = y - this.#lastY;
		this.#lastY = y;
		if (desktop || delta === 0) return false;
		this.#direction = Math.sign(delta);
		this.offset = Math.max(0, Math.min(this.offset + delta, height, y));
		return true;
	}

	settle(height: number): void {
		this.offset = this.#direction > 0 ? Math.min(height, this.#lastY) : 0;
	}
}
