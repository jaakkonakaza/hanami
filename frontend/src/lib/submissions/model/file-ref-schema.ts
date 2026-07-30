import * as v from 'valibot';
import { parseFileKey } from './file-ref';

export const canonicalFileKeySchema = v.pipe(
	v.string(),
	v.check((key) => {
		try {
			parseFileKey(key);
			return true;
		} catch {
			return false;
		}
	}, 'File key is invalid')
);
