import { describe, expect, it } from 'vitest';
import { annotationId, type Annotation } from '$lib/annotations/annotations';
import { ann, helloBest, utilBest } from './test-fixtures';
import { mapNonEmptyAnnotations } from './fingerprint';

describe('mapNonEmptyAnnotations', () => {
	it('drops empty keys while preserving entry and annotation order', () => {
		const annotations: Record<string, Annotation[]> = {
			empty: [],
			[helloBest]: [
				ann('<p>first</p>', { id: 'Annotation01' }),
				ann('<p>second</p>', { id: 'Annotation02' })
			],
			[utilBest]: [ann('<p>third</p>', { id: 'Annotation03' })]
		};

		expect(mapNonEmptyAnnotations(annotations, annotationId)).toEqual([
			[helloBest, ['Annotation01', 'Annotation02']],
			[utilBest, ['Annotation03']]
		]);
	});
});
