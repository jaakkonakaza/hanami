export type RequestFailure = {
	status: number;
	code: string;
	detail?: string;
	requestId?: string;
	fieldErrors?: Record<string, string[]>;
};
