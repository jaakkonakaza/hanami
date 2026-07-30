export class ResponseBodyTooLargeError extends Error {}

export async function readBoundedResponseBytes(
	response: Response,
	limit: number
): Promise<Uint8Array> {
	const declaredLength = Number(response.headers.get('content-length'));
	if (Number.isFinite(declaredLength) && declaredLength > limit) {
		await response.body?.cancel().catch(() => undefined);
		throw new ResponseBodyTooLargeError();
	}
	if (!response.body) return new Uint8Array();
	const result = await collectResponseChunks(response.body, limit);
	const bytes = new Uint8Array(result.size);
	let offset = 0;
	for (const chunk of result.chunks) {
		bytes.set(chunk, offset);
		offset += chunk.byteLength;
	}
	return bytes;
}

async function collectResponseChunks(
	stream: ReadableStream<Uint8Array>,
	limit: number
): Promise<{ chunks: Uint8Array[]; size: number }> {
	const chunks: Uint8Array[] = [];
	let size = 0;
	for await (const value of stream) {
		size += value.byteLength;
		if (size > limit) throw new ResponseBodyTooLargeError();
		chunks.push(value);
	}
	return { chunks, size };
}

export async function readBoundedResponseText(
	response: Response,
	limit: number,
	fatalUtf8 = false
): Promise<string> {
	return new TextDecoder('utf-8', { fatal: fatalUtf8 }).decode(
		await readBoundedResponseBytes(response, limit)
	);
}
