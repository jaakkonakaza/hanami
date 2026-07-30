export function positivePathId(value: string): number {
	if (!/^[1-9]\d*$/.test(value)) throw new TypeError('Path identifier must be a positive integer');
	const id = Number(value);
	if (!Number.isSafeInteger(id))
		throw new TypeError('Path identifier exceeds the safe integer range');
	return id;
}
