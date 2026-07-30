type GradingQueueMember = {
	id: number;
	fullName: string | null;
};

export type GradingQueueEntry = {
	studentId: number;
	submissionId: number | null;
	submissionTime: string | null;
	autoGrade: number | null;
	submissionTags: string[];
	languageTags: string[];
	claimedTagSlugs: string[];
	assessmentStatus: 'DRAFT' | 'READY' | 'SENT' | null;
	assessmentPoints: number | null;
	graderUserId: number | null;
	members: GradingQueueMember[];
	assigneeUserId: number | null;
	gradingMode: 'AUTOMATIC' | 'MANUAL';
};

export type GradingQueue = {
	exerciseId: number;
	exerciseName: string;
	exerciseMaxPoints: number;
	entries: GradingQueueEntry[];
	summary: {
		total: number;
		unassigned: number;
		draft: number;
		ready: number;
		sent: number;
	};
	filteredTotal: number;
	graderUserIds: number[];
	previousCursor: string | null;
	nextCursor: string | null;
};

export type GradingQueueQuery = {
	cursor?: string | null;
	search?: string;
	assignee?: 'all' | 'unassigned' | number;
	status?: 'ALL' | 'NOT_STARTED' | 'DRAFT' | 'READY' | 'SENT';
	sort?: 'students' | 'submission' | 'points' | 'assignee' | 'status' | 'student-id';
	direction?: 'asc' | 'desc';
	anchorStudentId?: number | null;
	scope?: 'all' | 'workspace';
};

export type ExerciseScope = {
	weekId: number;
	module: string;
	submittableFileNames: string[];
};
