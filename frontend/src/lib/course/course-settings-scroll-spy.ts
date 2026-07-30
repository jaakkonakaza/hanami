import {
	createScrollSpy,
	scrollSpyBoundaryForProgress,
	scrollSpyItemForViewport,
	scrollSpyNearestBoundary,
	type ScrollSpyPosition
} from '$lib/utils/scroll-spy';

export type SettingsSectionPosition = ScrollSpyPosition;
export const settingsSectionNearestBoundary = scrollSpyNearestBoundary;

export function settingsSectionForViewport(
	sections: SettingsSectionPosition[],
	viewport: { top: number; bottom: number },
	atEnd: boolean,
	scrollProgress: number
): string | null {
	const boundary = scrollSpyBoundaryForProgress(viewport, scrollProgress);
	return scrollSpyItemForViewport(sections, atEnd, boundary);
}

type CourseSettingsScrollSpyOptions = {
	sectionIds: readonly string[];
	lockedId: string | null;
	onactive: (id: string) => void;
	onsettled: () => void;
};

export const courseSettingsScrollSpy = createScrollSpy<CourseSettingsScrollSpyOptions>({
	itemIds: (options) => options.sectionIds,
	itemElement: (node, id) =>
		node.querySelector<HTMLElement>(`#${CSS.escape(id)}`)?.closest<HTMLElement>('section') ?? null
});
