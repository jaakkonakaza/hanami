import { isImageFilename } from '$lib/files/images';
import type { FileLocator, FileRef } from '$lib/submissions/model/file-ref';
import { assignmentFileNodeId, assignmentNodeId, fileNodeId, moduleNodeId } from './file-tree-ids';
import type { Assignment, Week } from '$lib/course/model/progress';

type Icon = 'folder' | 'svelte' | 'js' | 'image' | 'book' | 'package';

export type FileTreeItem = {
	id: string;
	title: string;
	icon: Icon;
	children?: FileTreeItem[];
	points?: number;
	maxPoints?: number;
	loaded?: boolean;
	pointsLoaded?: boolean;
	disabled?: boolean;
	kind?: 'week' | 'module' | 'file' | 'group' | 'version';
	locator?: FileLocator;
	ref?: FileRef;
	versionCount?: number;
	latestSubmissionTime?: number;
	isBest?: boolean;
	open?: boolean;
	openVersionCount?: number;
	openFileCount?: number;
};

export type TreeViewMode = 'module' | 'assignment';

const fileIcon = (filename: string): Icon => (isImageFilename(filename) ? 'image' : 'js');

const latestSubmissionMillis = (assignments: Assignment[]): number | undefined => {
	let latest: number | undefined;
	for (const assignment of assignments) {
		for (const submission of assignment.submissionsWithPoints) {
			const time = Date.parse(submission.submissionTime);
			if (!Number.isNaN(time) && (latest === undefined || time > latest)) latest = time;
		}
	}
	return latest;
};

const latestOfChildren = (items: FileTreeItem[]): number | undefined => {
	let latest: number | undefined;
	for (const item of items) {
		if (
			item.latestSubmissionTime !== undefined &&
			(latest === undefined || item.latestSubmissionTime > latest)
		) {
			latest = item.latestSubmissionTime;
		}
	}
	return latest;
};

const assignmentTree = (weeks: Week[], studentPointsLoaded: boolean): FileTreeItem[] =>
	weeks.map((week) => {
		const points = week.assignments.reduce((sum, assignment) => sum + assignment.points, 0);
		const weekDisabled = studentPointsLoaded && points === 0;
		const children = week.assignments
			.filter(
				(assignment) =>
					assignment.submittableFileNames.length > 0 && week.modules.includes(assignment.moduleName)
			)
			.map((assignment): FileTreeItem => {
				const latest = latestSubmissionMillis([assignment]);
				const disabled = weekDisabled || (studentPointsLoaded && assignment.submissionCount === 0);
				return {
					id: assignmentNodeId(week.id, assignment.moduleName, assignment.id),
					title: assignment.name.fi,
					icon: 'folder',
					kind: 'module',
					loaded: false,
					disabled,
					...(latest !== undefined ? { latestSubmissionTime: latest } : {}),
					children: assignment.submittableFileNames.map((filename) => ({
						id: assignmentFileNodeId(week.id, assignment.moduleName, filename, assignment.id),
						title: filename,
						icon: fileIcon(filename),
						kind: 'file',
						loaded: disabled,
						points: assignment.points,
						maxPoints: assignment.maxPoints,
						pointsLoaded: studentPointsLoaded,
						disabled,
						locator: {
							weekId: week.id,
							module: assignment.moduleName,
							filename,
							exerciseId: assignment.id
						},
						versionCount: assignment.submissionsWithPoints.length,
						...(latest !== undefined ? { latestSubmissionTime: latest } : {})
					}))
				};
			});
		const latest = latestOfChildren(children);
		return {
			id: String(week.id),
			title: week.name.fi,
			icon: 'book',
			kind: 'week',
			points: week.points,
			maxPoints: week.maxPoints,
			loaded: studentPointsLoaded,
			pointsLoaded: studentPointsLoaded,
			disabled: weekDisabled,
			...(latest !== undefined ? { latestSubmissionTime: latest } : {}),
			children
		};
	});

const moduleTree = (weeks: Week[], studentPointsLoaded: boolean): FileTreeItem[] => {
	const assignmentsByModule = new Map<string, Assignment[]>();
	const filenamesByModule = new Map<string, Set<string>>();
	for (const week of weeks) {
		for (const assignment of week.assignments) {
			const id = moduleNodeId(week.id, assignment.moduleName);
			const assignments = assignmentsByModule.get(id) ?? [];
			assignments.push(assignment);
			assignmentsByModule.set(id, assignments);
			const filenames = filenamesByModule.get(id) ?? new Set<string>();
			assignment.submittableFileNames.forEach((filename) => filenames.add(filename));
			filenamesByModule.set(id, filenames);
		}
	}

	return weeks.map((week) => {
		const points = week.assignments.reduce((sum, assignment) => sum + assignment.points, 0);
		const weekDisabled = studentPointsLoaded && points === 0;
		const children = week.modules.map((moduleName): FileTreeItem => {
			const moduleId = moduleNodeId(week.id, moduleName);
			const moduleAssignments = assignmentsByModule.get(moduleId) ?? [];
			const files = [...(filenamesByModule.get(moduleId) ?? [])].map((filename): FileTreeItem => {
				const latestBest = week.moduleFiles[moduleName]?.find((file) => file.filename === filename);
				const assignment =
					(latestBest?.exerciseId != null
						? moduleAssignments.find(({ id }) => id === latestBest.exerciseId)
						: undefined) ??
					moduleAssignments.find(({ submittableFileNames }) =>
						submittableFileNames.includes(filename)
					);
				const fileAssignments = moduleAssignments.filter(({ submittableFileNames }) =>
					submittableFileNames.includes(filename)
				);
				const latest = latestSubmissionMillis(fileAssignments);
				const disabled = weekDisabled || (studentPointsLoaded && assignment?.submissionCount === 0);
				return {
					id: fileNodeId(week.id, moduleName, filename),
					title: filename,
					icon: fileIcon(filename),
					kind: 'file',
					loaded: disabled,
					points: assignment?.points ?? 0,
					maxPoints: assignment?.maxPoints ?? 0,
					pointsLoaded: studentPointsLoaded,
					disabled,
					locator: { weekId: week.id, module: moduleName, filename },
					versionCount: fileAssignments.reduce(
						(sum, item) => sum + item.submissionsWithPoints.length,
						0
					),
					...(latest !== undefined ? { latestSubmissionTime: latest } : {})
				};
			});
			const latest = latestOfChildren(files);
			return {
				id: moduleId,
				title: moduleName,
				icon: 'folder',
				kind: 'module',
				loaded: false,
				disabled: weekDisabled,
				...(latest !== undefined ? { latestSubmissionTime: latest } : {}),
				children: files
			};
		});
		const latest = latestOfChildren(children);
		return {
			id: String(week.id),
			title: week.name.fi,
			icon: 'book',
			kind: 'week',
			points: week.points,
			maxPoints: week.maxPoints,
			loaded: studentPointsLoaded,
			pointsLoaded: studentPointsLoaded,
			disabled: weekDisabled,
			...(latest !== undefined ? { latestSubmissionTime: latest } : {}),
			children
		};
	});
};

export const createFileTree = (
	weeks: Week[],
	studentPointsLoaded: boolean = false,
	options: { view: TreeViewMode }
): FileTreeItem[] =>
	options.view === 'assignment'
		? assignmentTree(weeks, studentPointsLoaded)
		: moduleTree(weeks, studentPointsLoaded);
