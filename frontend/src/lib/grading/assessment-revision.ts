import * as v from 'valibot';

export const assessmentRevisionSchema = v.pipe(v.string(), v.uuid());
