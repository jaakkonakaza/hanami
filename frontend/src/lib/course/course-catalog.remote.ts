import { query } from '$app/server';
import * as v from 'valibot';
import { courseCatalogService } from './server/course-catalog-service.server';
import { courseCursorSchema } from './course-pagination';

const cursorSchema = v.nullable(courseCursorSchema);

export const loadCourseCatalogPage = query(
	v.object({
		cursors: v.object({
			public: cursorSchema,
			owned: cursorSchema,
			discovery: cursorSchema
		}),
		reset: v.boolean(),
		search: v.pipe(v.string(), v.maxLength(100)),
		signedIn: v.boolean()
	}),
	(input) => courseCatalogService.load(input)
);
