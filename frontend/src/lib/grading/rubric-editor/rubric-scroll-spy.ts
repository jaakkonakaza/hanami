import {
	createScrollSpy,
	scrollSpyBoundaryForProgress,
	scrollSpyItemForViewport,
	scrollSpyNearestBoundary,
	type ScrollSpyPosition,
	type ScrollSpyViewport
} from '$lib/utils/scroll-spy';

export type CategoryPosition = ScrollSpyPosition;
export const categoryNearestBoundary = scrollSpyNearestBoundary;

export function categoryForViewport(
	categories: CategoryPosition[],
	viewport: ScrollSpyViewport,
	atEnd: boolean,
	scrollProgress: number
): string | null {
	const boundary = scrollSpyBoundaryForProgress(viewport, scrollProgress);
	return scrollSpyItemForViewport(categories, atEnd, boundary);
}

type RubricScrollSpyOptions = {
	categoryIds: string[];
	lockedId: string | null;
	onactive: (id: string) => void;
	onsettled: () => void;
};

export const rubricScrollSpy = createScrollSpy<RubricScrollSpyOptions>({
	itemIds: (options) => options.categoryIds,
	itemElement: (node, id) => {
		const category = node.querySelector<HTMLElement>(`[data-category-id="${CSS.escape(id)}"]`);
		return category?.querySelector<HTMLElement>('[data-rubric-category-trigger]') ?? category;
	}
});
