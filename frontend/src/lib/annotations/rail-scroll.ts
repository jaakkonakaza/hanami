export type ScrollAlignment = {
	source: number;
	target: number;
};

export type SourceAnchor = {
	id: string;
	viewportY: number;
};

/** The one or two anchors surrounding `position`, from a list ordered by `viewportY`. Two anchors
 *  give the rail something to interpolate between; one means `position` sits outside the range. */
export function bracketingAnchors<T extends { viewportY: number }>(
	anchors: readonly T[],
	position: number
): T[] {
	if (anchors.length === 0) return [];
	const nextIndex = anchors.findIndex((anchor) => anchor.viewportY >= position);
	if (nextIndex === 0) return [anchors[0]];
	if (nextIndex === -1) return [anchors[anchors.length - 1]];
	return [anchors[nextIndex - 1], anchors[nextIndex]];
}

/** Rail offset for `position`, interpolated so the rail glides rather than jumping between
 *  annotations. Outside the annotated range the nearest alignment holds. */
export function interpolatedScrollTarget(
	alignments: readonly ScrollAlignment[],
	position: number
): number | null {
	if (alignments.length === 0) return null;
	const nextIndex = alignments.findIndex((alignment) => alignment.source >= position);
	if (nextIndex === 0) return alignments[0].target;
	if (nextIndex === -1) return alignments[alignments.length - 1].target;
	const previous = alignments[nextIndex - 1];
	const next = alignments[nextIndex];
	const distance = next.source - previous.source;
	if (distance <= 0) return next.target;
	const progress = (position - previous.source) / distance;
	return previous.target + (next.target - previous.target) * progress;
}
