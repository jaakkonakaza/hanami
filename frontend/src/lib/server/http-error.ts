import { error } from '@sveltejs/kit';

export function throwBackendError(status: number, message: string): never {
	const safeStatus = status >= 400 && status <= 599 ? status : 500;
	return error(safeStatus as 400, message);
}
