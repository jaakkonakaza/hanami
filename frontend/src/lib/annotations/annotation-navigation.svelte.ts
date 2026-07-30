import { getContext, setContext } from 'svelte';
import { SvelteMap } from 'svelte/reactivity';
import { bracketingAnchors, type SourceAnchor } from './rail-scroll';

export type AnnotationSourceRegistration = {
	reveal: () => void | Promise<void>;
	focus?: () => void | Promise<void>;
	/** Viewport centre of this annotation in pixels, or null while it has no layout. Only sources
	 *  that report geometry take part in rail scroll following. */
	viewportY?: () => number | null;
};

export type AnnotationRailRegistration = {
	reveal: () => void | Promise<void>;
	focus?: () => void | Promise<void>;
};

/** Scrolls the rail so `anchors` line up with their source positions around `viewportCenter`. */
export type AnnotationRailAligner = (
	anchors: readonly SourceAnchor[],
	viewportCenter: number
) => void;

const ANNOTATION_NAVIGATION = Symbol('annotation-navigation');

type Registration = {
	reveal: () => void | Promise<void>;
	focus?: () => void | Promise<void>;
	viewportY?: () => number | null;
};

type PendingNavigation = { id: string; focus: boolean; activation: number };

class NavigationTargets {
	#registrations = new SvelteMap<string, Registration>();
	#pending: PendingNavigation | null = null;

	register(id: string, registration: Registration, currentActivation: () => number): () => void {
		this.#registrations.set(id, registration);
		const pending = this.#pending;
		if (pending?.id === id && pending.activation === currentActivation()) {
			this.#pending = null;
			void this.#run(registration, pending, currentActivation);
		}
		return () => {
			if (this.#registrations.get(id) === registration) this.#registrations.delete(id);
		};
	}

	clearPending(): void {
		this.#pending = null;
	}

	/** Measured positions of every registration reporting geometry, ordered top to bottom. */
	anchors(): SourceAnchor[] {
		const measured: SourceAnchor[] = [];
		for (const [id, registration] of this.#registrations) {
			const viewportY = registration.viewportY?.();
			if (viewportY !== undefined && viewportY !== null) measured.push({ id, viewportY });
		}
		return measured.sort((a, b) => a.viewportY - b.viewportY);
	}

	async reveal(pending: PendingNavigation, currentActivation: () => number): Promise<void> {
		const registration = this.#registrations.get(pending.id);
		if (!registration) {
			this.#pending = pending;
			return;
		}
		this.#pending = null;
		await this.#run(registration, pending, currentActivation);
	}

	async #run(
		registration: Registration,
		pending: PendingNavigation,
		currentActivation: () => number
	): Promise<void> {
		await registration.reveal();
		if (pending.activation !== currentActivation() || !pending.focus) return;
		await registration.focus?.();
	}
}

export class AnnotationNavigationController {
	selectedId = $state<string | null>(null);
	/** Annotation under the pointer on either side, so hovering code highlights its comment and
	 *  hovering a comment highlights its code. */
	hoveredId = $state<string | null>(null);
	#sources = new NavigationTargets();
	#sourceActivators = new SvelteMap<string, () => void | Promise<void>>();
	#railEntries = new NavigationTargets();
	#railAligner: AnnotationRailAligner | null = null;
	#activation = 0;
	/** The element the annotated source scrolls in, published by the source side so the rail can
	 *  follow the right scroller rather than listening to every scroll on the page. */
	sourceScroller = $state<HTMLElement | null>(null);

	hover(id: string | null): void {
		this.hoveredId = id;
	}

	clearSelection(): void {
		this.#activation += 1;
		this.selectedId = null;
		this.#sources.clearPending();
		this.#railEntries.clearPending();
	}

	registerSource(id: string, registration: AnnotationSourceRegistration): () => void {
		return this.#sources.register(id, registration, () => this.#activation);
	}

	registerSourceActivator(id: string, activate: () => void | Promise<void>): () => void {
		this.#sourceActivators.set(id, activate);
		return () => {
			if (this.#sourceActivators.get(id) === activate) this.#sourceActivators.delete(id);
		};
	}

	registerRailEntry(id: string, registration: AnnotationRailRegistration): () => void {
		return this.#railEntries.register(id, registration, () => this.#activation);
	}

	registerRailAligner(align: AnnotationRailAligner): () => void {
		this.#railAligner = align;
		return () => {
			if (this.#railAligner === align) this.#railAligner = null;
		};
	}

	/** Keeps the rail level with the source pane as it scrolls. A no-op until a rail aligner, sources
	 *  reporting geometry and the source region are all present, which excludes rails over non-code
	 *  sources. The centre comes from the source region rather than the window, because the pane is
	 *  what scrolls and it does not start at the top of the screen. */
	alignRail(): void {
		const align = this.#railAligner;
		if (!align) return;
		const anchors = this.#sources.anchors();
		if (anchors.length === 0) return;
		const source = this.sourceScroller?.getBoundingClientRect();
		if (!source) return;
		const viewportCenter = source.top + source.height / 2;
		align(bracketingAnchors(anchors, viewportCenter), viewportCenter);
	}

	async revealSource(id: string, options: { focus?: boolean } = {}): Promise<void> {
		const activation = ++this.#activation;
		this.selectedId = id;
		this.#railEntries.clearPending();
		const pending = { id, focus: options.focus === true, activation };
		this.#sources.clearPending();
		await this.#sourceActivators.get(id)?.();
		if (activation !== this.#activation) return;
		await this.#sources.reveal(pending, () => this.#activation);
	}

	async revealRailEntry(id: string, options: { focus?: boolean } = {}): Promise<void> {
		const activation = ++this.#activation;
		this.selectedId = id;
		this.#sources.clearPending();
		const pending = { id, focus: options.focus === true, activation };
		await this.#railEntries.reveal(pending, () => this.#activation);
	}
}

export function provideAnnotationNavigation(
	controller = new AnnotationNavigationController()
): AnnotationNavigationController {
	setContext(ANNOTATION_NAVIGATION, controller);
	return controller;
}

export function getAnnotationNavigation(): AnnotationNavigationController {
	return getContext<AnnotationNavigationController>(ANNOTATION_NAVIGATION);
}

export function getOptionalAnnotationNavigation(): AnnotationNavigationController | null {
	return getContext<AnnotationNavigationController | undefined>(ANNOTATION_NAVIGATION) ?? null;
}
