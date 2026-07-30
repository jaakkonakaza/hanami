import { describe, expect, it } from 'vitest';
import { relocateWholeLineRegion } from './test-course-source-anchor';

describe('relocateWholeLineRegion', () => {
	it('uses stable semantic context instead of the nearest repeated line', () => {
		const template = [
			'def first():',
			'    value = repeated()',
			'',
			'def intended():',
			'    value = repeated()',
			'',
			'def last():',
			'    value = repeated()'
		].join('\n');
		const submitted = [
			'def first():',
			'    value = repeated()',
			'',
			'# inserted near the original line number',
			'',
			'def intended():',
			'    # inserted inside the intended function',
			'    value = repeated()',
			'',
			'def last():',
			'    value = repeated()'
		].join('\n');

		expect(relocateWholeLineRegion(template, submitted, { startLine: 5, endLine: 5 })).toEqual({
			region: { startLine: 8, endLine: 8 },
			anchor: { before: 'def intended():', after: 'def last():' }
		});
	});

	it('rejects a repeated selection without stable context', () => {
		expect(() =>
			relocateWholeLineRegion('same\nsame', 'same\nsame\nsame', {
				startLine: 2,
				endLine: 2
			})
		).toThrow('no stable preceding context');
	});

	it('anchors to declarations that survive per-student docstring rewrites', () => {
		const source = [
			'def rule_02():',
			'    """Unique but mutable documentation."""',
			'    total = 0',
			'    weight = position + 1',
			'    return total',
			'',
			'def rule_03():',
			'    return 3'
		].join('\n');

		expect(relocateWholeLineRegion(source, source, { startLine: 4 })).toEqual({
			region: { startLine: 4 },
			anchor: { before: 'def rule_02():', after: 'def rule_03():' }
		});
	});
});
