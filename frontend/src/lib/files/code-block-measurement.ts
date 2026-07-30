import { measuredCodeLayout, type CodeLayout } from './codeblock-layout';

export class CodeBlockMeasurement {
	readonly #lineElements: HTMLElement[] = [];
	readonly #update: (layout: CodeLayout) => void;
	#container: HTMLElement | null = null;

	constructor(update: (layout: CodeLayout) => void) {
		this.#update = update;
	}

	setContainer(container: HTMLElement | null): void {
		this.#container = container;
	}

	measure = (): void => {
		const container = this.#container;
		if (!container) return;
		const line = this.#lineElements.find((element) => element !== undefined);
		const metrics = {
			originTop: (line?.offsetParent ?? container).getBoundingClientRect().top,
			lineHeight: line ? parseFloat(getComputedStyle(line).lineHeight) : 0
		};
		this.#update(measuredCodeLayout(container, this.#lineElements, metrics));
	};

	observeWidth(sensor: HTMLElement | null): () => void {
		let frame: number | null = null;
		const scheduleMeasure = () => {
			if (frame !== null) cancelAnimationFrame(frame);
			frame = requestAnimationFrame(() => {
				frame = null;
				this.measure();
			});
		};
		const observer = new ResizeObserver(scheduleMeasure);
		let active = true;
		if (sensor) observer.observe(sensor);
		this.measure();
		void document.fonts.ready.then(() => {
			if (active) this.measure();
		});
		return () => {
			active = false;
			observer.disconnect();
			if (frame !== null) cancelAnimationFrame(frame);
		};
	}

	observeEditor = (node: HTMLElement) => {
		let frame: number | null = null;
		const observer = new ResizeObserver(() => {
			if (frame !== null) cancelAnimationFrame(frame);
			frame = requestAnimationFrame(() => {
				frame = null;
				this.measure();
			});
		});
		observer.observe(node);
		return {
			destroy: () => {
				observer.disconnect();
				if (frame !== null) cancelAnimationFrame(frame);
			}
		};
	};

	registerLine = (node: HTMLElement, index: number) => {
		this.#lineElements[index] = node;
		return {
			destroy: () => {
				if (this.#lineElements[index] === node) delete this.#lineElements[index];
			}
		};
	};
}
