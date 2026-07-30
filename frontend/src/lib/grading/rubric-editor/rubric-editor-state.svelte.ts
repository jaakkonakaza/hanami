import { SvelteMap, SvelteSet } from 'svelte/reactivity';
import type {
	Rubric,
	RubricAggregation,
	RubricCategory,
	RubricType
} from '$lib/grading/rubric-model';
import { gradeTotalMax } from '$lib/grading/rubric';
import { generatedId } from '$lib/utils/generated-id';
import { m } from '$lib/paraglide/messages';
import {
	editableRubric,
	localizedFields,
	matchingCategories,
	moveItem,
	rubricFingerprint
} from './rubric-editor';
import { convertedRubric, distributedMaxima, skeletonCategory } from './skeletons';

export type RubricUndoFocus =
	| { kind: 'category'; id: string }
	| { kind: 'phrase'; id: string }
	| { kind: 'matrix-column'; id: string };
export type RubricUndoAction = {
	id: number;
	message: string;
	run: () => void;
	focus: RubricUndoFocus | null;
};

type EditorNavigation = {
	categoryQuery: string;
	activeCategoryId: string;
	scrollingToCategoryId: string | null;
	expandedCategories: string[];
};

export class RubricEditorState {
	readonly languages: string[];
	rubric = $state<Rubric>({ title: '', type: 'points', aggregation: 'sum', categories: [] });
	revision = $state<number | null>(null);
	baseline = $state('');
	categoryQuery = $state('');
	activeLanguage = $state('');
	activeCategoryId = $state('');
	scrollingToCategoryId = $state<string | null>(null);
	undoAction = $state<RubricUndoAction | null>(null);
	/**
	 * Whether a scoring type has been picked. Latched at every wholesale draft replacement rather
	 * than read off the criteria, so removing the last criterion cannot reopen the type chooser.
	 */
	typeChosen = $state(false);
	readonly expandedCategories = new SvelteSet<string>();
	private readonly summedMatrixMaxima = new SvelteMap<string, number>();

	constructor(initial: Rubric, languages: string[], revision: number | null = null) {
		this.languages = languages;
		this.activeLanguage = languages[0] ?? 'en';
		this.rubric = initial;
		this.revision = revision;
		this.baseline = rubricFingerprint(initial);
		this.typeChosen = initial.categories.length > 0;
		this.activeCategoryId = initial.categories[0]?.id ?? '';
		if (this.activeCategoryId) this.expandedCategories.add(this.activeCategoryId);
		this.rememberSummedMatrixMaxima();
	}

	get fingerprint(): string {
		return rubricFingerprint(this.rubric);
	}
	get dirty(): boolean {
		return this.fingerprint !== this.baseline;
	}
	get total(): number {
		return gradeTotalMax(this.rubric);
	}
	get visibleCategories(): RubricCategory[] {
		return matchingCategories(this.rubric, this.categoryQuery);
	}

	useSkeleton(rubric: Rubric): void {
		this.rubric = editableRubric(rubric, this.languages, false);
		this.typeChosen = true;
		this.categoryQuery = '';
		this.undoAction = null;
		this.resetNavigation();
		this.rememberSummedMatrixMaxima();
	}

	convertType(next: RubricType): void {
		if (this.rubric.type === next) return;
		const previousRubric = structuredClone($state.snapshot(this.rubric)) as Rubric;
		const previousNavigation = this.navigation();
		this.rubric = convertedRubric(previousRubric, next, this.languages);
		this.resetNavigation();
		this.rememberSummedMatrixMaxima();
		this.showUndo(m.rubrics_type_changed(), () => {
			this.rubric = previousRubric;
			this.restoreNavigation(previousNavigation);
			this.rememberSummedMatrixMaxima();
		});
	}

	setAggregation(next: RubricAggregation, exerciseMaxPoints: number): void {
		if (this.rubric.aggregation === next) return;
		const target = Math.max(1, Math.round(exerciseMaxPoints));
		if (next === 'average') {
			this.rememberSummedMatrixMaxima();
			this.rubric = {
				...this.rubric,
				aggregation: next,
				outputMaxPoints: target,
				categories:
					this.rubric.type === 'matrix'
						? this.rubric.categories.map((category) => ({ ...category, maxPoints: 0 }))
						: this.rubric.categories
			};
			return;
		}
		const existingMaxima = this.rubric.categories.map((category) => {
			if (this.rubric.type === 'scale') return Math.max(1, category.gradeScale?.max ?? 1);
			if (this.rubric.type === 'matrix') {
				return Math.max(1, this.summedMatrixMaxima.get(category.id) ?? category.maxPoints);
			}
			return Math.max(1, category.maxPoints);
		});
		const existingTotal = existingMaxima.reduce((sum, maximum) => sum + maximum, 0);
		const maxima =
			existingTotal === target
				? existingMaxima
				: this.rubric.categories.length <= target
					? distributedMaxima(target, this.rubric.categories.length)
					: existingMaxima;
		this.rubric = {
			...this.rubric,
			aggregation: next,
			outputMaxPoints: null,
			categories: this.rubric.categories.map((category, index) => {
				const maximum = maxima[index] ?? 1;
				if (this.rubric.type === 'scale') {
					return {
						...category,
						gradeScale: {
							max: maximum,
							step: Math.min(Math.max(1, category.gradeScale?.step ?? 1), maximum)
						}
					};
				}
				return { ...category, maxPoints: maximum };
			})
		};
		this.rememberSummedMatrixMaxima();
	}

	matchExerciseMaximum(exerciseMaxPoints: number): void {
		if (this.rubric.aggregation === 'average') {
			this.rubric.outputMaxPoints = Math.max(1, Math.round(exerciseMaxPoints));
			return;
		}
		this.distributeEvenly(exerciseMaxPoints);
	}

	distributeEvenly(exerciseMaxPoints: number): void {
		if (this.rubric.categories.length > Math.round(exerciseMaxPoints)) return;
		const maxima = distributedMaxima(exerciseMaxPoints, this.rubric.categories.length);
		this.rubric.categories.forEach((category, index) => {
			const maximum = maxima[index];
			if (this.rubric.type === 'scale') {
				const step = Math.min(Math.max(1, Math.round(category.gradeScale?.step ?? 1)), maximum);
				category.gradeScale = { max: maximum, step };
			} else {
				category.maxPoints = maximum;
			}
		});
	}

	addMatrixColumn(): void {
		const id = generatedId();
		const position = (this.rubric.columns?.length ?? 0) + 1;
		const fractions =
			position === 1
				? [100]
				: Array.from({ length: position }, (_, index) =>
						Math.round((index * 100) / (position - 1))
					);
		const labels: Record<string, string> = {
			en: `Level ${position}`,
			fi: `Taso ${position}`,
			sv: `Nivå ${position}`
		};
		this.rubric.columns = [
			...(this.rubric.columns ?? []),
			{
				id,
				title: localizedFields(labels, this.languages, false),
				fraction: 100
			}
		];
		this.rubric.columns.forEach((column, index) => {
			column.fraction = fractions[index];
		});
		for (const category of this.rubric.categories) {
			category.levels = [
				...(category.levels ?? []),
				{
					id: generatedId(),
					columnId: id,
					descriptor: localizedFields(null, this.languages, false)
				}
			];
		}
	}

	removeMatrixColumn(columnId: string): void {
		const columnIndex = (this.rubric.columns ?? []).findIndex((column) => column.id === columnId);
		const removedColumn = this.rubric.columns?.[columnIndex];
		if (!removedColumn) return;
		const removedLevels = this.rubric.categories.flatMap((category) => {
			const levelIndex = (category.levels ?? []).findIndex((level) => level.columnId === columnId);
			const level = category.levels?.[levelIndex];
			return level ? [{ categoryId: category.id, levelIndex, level }] : [];
		});
		this.rubric.columns = (this.rubric.columns ?? []).filter((column) => column.id !== columnId);
		for (const category of this.rubric.categories) {
			category.levels = (category.levels ?? []).filter((level) => level.columnId !== columnId);
		}
		this.showUndo(
			m.rubrics_matrix_column_removed(),
			() => {
				const columns = [...(this.rubric.columns ?? [])];
				columns.splice(Math.min(columnIndex, columns.length), 0, removedColumn);
				this.rubric.columns = columns;
				for (const removed of removedLevels) {
					const category = this.rubric.categories.find(
						(candidate) => candidate.id === removed.categoryId
					);
					if (!category) continue;
					const levels = [...(category.levels ?? [])];
					levels.splice(Math.min(removed.levelIndex, levels.length), 0, removed.level);
					category.levels = levels;
				}
			},
			{ kind: 'matrix-column', id: removedColumn.id }
		);
	}

	moveMatrixColumn(index: number, offset: -1 | 1): void {
		this.rubric.columns = moveItem(this.rubric.columns ?? [], index, offset);
	}

	discard(): void {
		this.rubric = editableRubric(JSON.parse(this.baseline) as Rubric, this.languages);
		this.typeChosen = this.rubric.categories.length > 0;
		this.resetNavigation();
		this.categoryQuery = '';
		this.undoAction = null;
		this.summedMatrixMaxima.clear();
		this.rememberSummedMatrixMaxima();
	}

	markSaved(rubric: Rubric, revision: number): void {
		this.baseline = rubricFingerprint(rubric);
		this.revision = revision;
		this.rememberSummedMatrixMaxima();
	}

	replaceSaved(rubric: Rubric, revision: number): void {
		this.rubric = editableRubric(rubric, this.languages);
		this.typeChosen = rubric.categories.length > 0;
		this.baseline = rubricFingerprint(rubric);
		this.revision = revision;
		this.summedMatrixMaxima.clear();
		this.rememberSummedMatrixMaxima();
	}

	replaceDraft(rubric: Rubric): void {
		const previousActiveCategoryId = this.activeCategoryId;
		const previousScrollingToCategoryId = this.scrollingToCategoryId;
		const previousExpandedCategories = [...this.expandedCategories];
		this.rubric = editableRubric(rubric, this.languages);
		this.typeChosen = rubric.categories.length > 0;
		const categoryIds = new SvelteSet(this.rubric.categories.map((category) => category.id));
		this.expandedCategories.clear();
		for (const id of previousExpandedCategories) {
			if (categoryIds.has(id)) this.expandedCategories.add(id);
		}
		const firstCategoryId = this.rubric.categories[0]?.id ?? '';
		if (this.expandedCategories.size === 0 && firstCategoryId) {
			this.expandedCategories.add(firstCategoryId);
		}
		this.activeCategoryId = categoryIds.has(previousActiveCategoryId)
			? previousActiveCategoryId
			: firstCategoryId;
		this.scrollingToCategoryId =
			previousScrollingToCategoryId && categoryIds.has(previousScrollingToCategoryId)
				? previousScrollingToCategoryId
				: null;
		this.rememberSummedMatrixMaxima();
	}

	selectCategory(id: string): void {
		this.categoryQuery = '';
		this.activeCategoryId = id;
		this.scrollingToCategoryId = id;
		this.expandedCategories.add(id);
	}

	toggleCategory(id: string, open: boolean): void {
		if (this.categoryQuery.trim()) return;
		if (open) {
			this.expandedCategories.add(id);
			this.activeCategoryId = id;
		} else this.expandedCategories.delete(id);
	}

	async addCategory(): Promise<string> {
		this.categoryQuery = '';
		const category = skeletonCategory(
			this.rubric.type,
			this.rubric.aggregation,
			this.rubric.columns ?? [],
			this.languages,
			1
		);
		this.rubric.categories.push(category);
		this.expandedCategories.add(category.id);
		this.activeCategoryId = category.id;
		this.scrollingToCategoryId = category.id;
		return category.id;
	}

	moveCategory(index: number, offset: -1 | 1): void {
		this.rubric.categories = moveItem(this.rubric.categories, index, offset);
	}

	removeCategory(index: number): void {
		const removed = this.rubric.categories[index];
		if (!removed) return;
		this.rubric.categories = this.rubric.categories.filter((_, candidate) => candidate !== index);
		this.expandedCategories.delete(removed.id);
		if (this.activeCategoryId === removed.id)
			this.activeCategoryId = this.rubric.categories[0]?.id ?? '';
		this.showUndo(
			m.rubrics_category_removed(),
			() => {
				this.rubric.categories.splice(index, 0, removed);
				this.expandedCategories.add(removed.id);
				this.activeCategoryId = removed.id;
			},
			{ kind: 'category', id: removed.id }
		);
	}

	async addPhrase(category: RubricCategory): Promise<string> {
		const id = generatedId();
		this.categoryQuery = '';
		this.expandedCategories.add(category.id);
		this.activeCategoryId = category.id;
		category.phrases.push({
			id,
			points: null,
			text: localizedFields(null, this.languages, false),
			tone: 'note',
			group: localizedFields(null, this.languages, false)
		});
		return id;
	}

	movePhrase(category: RubricCategory, index: number, offset: -1 | 1): void {
		category.phrases = moveItem(category.phrases, index, offset);
	}

	removePhrase(category: RubricCategory, index: number): void {
		const removed = category.phrases[index];
		if (!removed) return;
		category.phrases = category.phrases.filter((_, candidate) => candidate !== index);
		this.showUndo(m.rubrics_phrase_removed(), () => category.phrases.splice(index, 0, removed), {
			kind: 'phrase',
			id: removed.id
		});
	}

	undo(): RubricUndoFocus | null {
		const action = this.undoAction;
		action?.run();
		this.undoAction = null;
		return action?.focus ?? null;
	}

	private showUndo(message: string, run: () => void, focus: RubricUndoFocus | null = null): void {
		this.undoAction = { id: Date.now(), message, run, focus };
	}

	private rememberSummedMatrixMaxima(): void {
		if (this.rubric.type !== 'matrix') {
			this.summedMatrixMaxima.clear();
			return;
		}
		if (this.rubric.aggregation !== 'sum') return;
		this.summedMatrixMaxima.clear();
		for (const category of this.rubric.categories) {
			this.summedMatrixMaxima.set(category.id, Math.max(1, category.maxPoints));
		}
	}

	private navigation(): EditorNavigation {
		return {
			categoryQuery: this.categoryQuery,
			activeCategoryId: this.activeCategoryId,
			scrollingToCategoryId: this.scrollingToCategoryId,
			expandedCategories: [...this.expandedCategories]
		};
	}

	private restoreNavigation(navigation: EditorNavigation): void {
		this.categoryQuery = navigation.categoryQuery;
		this.activeCategoryId = navigation.activeCategoryId;
		this.scrollingToCategoryId = navigation.scrollingToCategoryId;
		this.expandedCategories.clear();
		for (const id of navigation.expandedCategories) this.expandedCategories.add(id);
	}

	private resetNavigation(): void {
		this.expandedCategories.clear();
		const first = this.rubric.categories[0];
		if (first) this.expandedCategories.add(first.id);
		this.activeCategoryId = first?.id ?? '';
		this.scrollingToCategoryId = null;
	}
}
