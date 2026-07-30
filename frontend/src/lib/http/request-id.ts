const REQUEST_ID_PATTERN = /^[A-Za-z0-9._:-]{1,128}$/;

export function safeRequestId(value: string | null | undefined): string | undefined {
	return value !== undefined && value !== null && REQUEST_ID_PATTERN.test(value)
		? value
		: undefined;
}

export function requestIdOrCreate(value: string | null | undefined): string {
	return safeRequestId(value) ?? crypto.randomUUID();
}
