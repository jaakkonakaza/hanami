type CourseRole = 'STUDENT' | 'ASSISTANT' | 'TEACHER';

export type Course = {
	id: number;
	slug: string;
	name: string;
	languages: string[];
	highlightLanguages: string[];
	role: CourseRole;
	available: boolean;
};

export type CourseList = {
	aplusUrl: string;
	courses: Course[];
	nextCursor: string | null;
};

export type FrontCourse = {
	id: number;
	slug: string;
	name: string;
	role: CourseRole | null;
	available: boolean | null;
};

type AvailableCourse = Pick<Course, 'id' | 'slug' | 'name' | 'languages'> & {
	ltiLoginUrl: string | null;
};

export type AllCourses = {
	aplusUrl: string;
	courses: AvailableCourse[];
	nextCursor: string | null;
};

export type CourseResponse = {
	aplusUrl: string;
	course: Course;
};

export type PublicCourseResponse = {
	aplusUrl: string;
	course: AvailableCourse;
};
