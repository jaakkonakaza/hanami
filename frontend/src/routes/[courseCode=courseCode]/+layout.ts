import { loadLowlightLanguages } from '$lib/utils/lowlight';
import type { LayoutLoad } from './$types';

export const load: LayoutLoad = async ({ data }) => {
	await loadLowlightLanguages(data.course?.highlightLanguages ?? []).catch(() => undefined);
	return data;
};
