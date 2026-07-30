import type { RemoteQuery } from '@sveltejs/kit';

export async function refreshRemoteQuery<T>(query: RemoteQuery<T>): Promise<T> {
	await query.refresh();
	return await query;
}
