export const moduleNodeId = (weekId: number, moduleName: string) => `${weekId}/${moduleName}`;

const fileNodeId = (weekId: number, moduleName: string, filename: string) =>
	`${moduleNodeId(weekId, moduleName)}/${filename}`;

export const assignmentNodeId = (weekId: number, moduleName: string, exerciseId: number) =>
	`${moduleNodeId(weekId, moduleName)}@e${exerciseId}`;

export const assignmentFileNodeId = (
	weekId: number,
	moduleName: string,
	filename: string,
	exerciseId: number
) => `${fileNodeId(weekId, moduleName, filename)}@e${exerciseId}`;

export { fileNodeId };
