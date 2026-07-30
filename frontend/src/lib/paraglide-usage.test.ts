import { describe, expect, it } from 'vitest';
import { m } from '$lib/paraglide/messages';
import enMessages from '../../messages/en.json';
import fiMessages from '../../messages/fi.json';

type Catalog = Record<string, unknown>;
type Variant = {
	declarations?: string[];
	match?: Record<string, string>;
};

const catalogs = [enMessages, fiMessages] as Catalog[];
const supportedFormatterNames = new Set(['plural', 'number', 'datetime', 'relativetime']);
const rawQuantityInput =
	/\{(?:count|total|shown|points|visible|enabled|discovered|cached|failed|sent|ready|max|number|n|m|tagCount|graderCount|warning|grade|maxPoints)\}/;
const countedEnglishNouns =
	'assistants?|assessments?|claims?|comments?|files?|graders?|lines?|phrases?|points?|students?|submissions?|versions?';
const pluralizedEnglishNoun = new RegExp(
	`\\{formatted[A-Za-z0-9]+\\}[^.!?]*\\b(?:${countedEnglishNouns})\\b`,
	'i'
);
const pluralCountedNounAfterOne = new RegExp(
	`\\b1 (?:${countedEnglishNouns.replaceAll('s?', 's')})\\b`,
	'i'
);

function variants(catalog: Catalog, key: string): Variant[] {
	const message = catalog[key];
	expect(Array.isArray(message), `${key} must use a Paraglide variant`).toBe(true);
	return message as Variant[];
}

function declarations(catalog: Catalog, key: string): string[] {
	return variants(catalog, key).flatMap((variant) => variant.declarations ?? []);
}

function renderedMessages(value: unknown): string[] {
	if (typeof value === 'string') return [value];
	if (!Array.isArray(value)) return [];
	return (value as Variant[]).flatMap((variant) => Object.values(variant.match ?? {}));
}

function inputNames(catalog: Catalog, key: string): string[] {
	return declarations(catalog, key).flatMap(
		(declaration) => declaration.match(/^input ([A-Za-z][A-Za-z0-9]*)$/)?.slice(1) ?? []
	);
}

function pluralInputNames(catalog: Catalog, key: string): string[] {
	return declarations(catalog, key).flatMap(
		(declaration) => declaration.match(/=\s*([A-Za-z][A-Za-z0-9]*):\s*plural\b/)?.slice(1) ?? []
	);
}

const countBearingKeys = Object.keys(enMessages).filter(
	(key) =>
		Array.isArray((enMessages as Catalog)[key]) && pluralInputNames(enMessages, key).length > 0
);

const messageFunctions: Record<string, unknown> = m;

function renderCounts(key: string, count: number, locale: 'en' | 'fi'): string {
	const inputs = Object.fromEntries(inputNames(enMessages, key).map((name) => [name, count]));
	const render = messageFunctions[key];
	if (typeof render !== 'function') throw new Error(`${key} is not a message function`);
	return String(render(inputs, { locale }));
}

describe('Paraglide message contracts', () => {
	it('keeps locale keys in parity', () => {
		expect(Object.keys(fiMessages).sort()).toEqual(Object.keys(enMessages).sort());
	});

	it('uses supported formatters with their required options', () => {
		for (const catalog of catalogs) {
			for (const [key, value] of Object.entries(catalog)) {
				if (!Array.isArray(value)) continue;
				for (const declaration of declarations(catalog, key)) {
					const formatter = declaration.match(/:\s*([A-Za-z][A-Za-z0-9]*)\b/)?.[1];
					if (!formatter) continue;
					expect(supportedFormatterNames.has(formatter), `${key}: ${declaration}`).toBe(true);
					if (formatter === 'datetime') {
						expect(declaration, `${key} must set a timeZone`).toMatch(/\btimeZone=/);
					}
					if (formatter === 'relativetime') {
						expect(declaration, `${key} must set a unit`).toMatch(/\bunit=/);
					}
				}
			}
		}
	});

	it('number-formats every value used for plural selection', () => {
		for (const catalog of catalogs) {
			for (const [key, value] of Object.entries(catalog)) {
				if (!Array.isArray(value)) continue;
				const messageDeclarations = declarations(catalog, key);
				for (const declaration of messageDeclarations) {
					const pluralInput = declaration.match(/=\s*([A-Za-z][A-Za-z0-9]*):\s*plural\b/)?.[1];
					if (!pluralInput) continue;
					expect(
						messageDeclarations.some((candidate) =>
							new RegExp(`=\\s*${pluralInput}:\\s*number\\b`).test(candidate)
						),
						`${key} must number-format ${pluralInput}`
					).toBe(true);
				}
			}
		}
	});

	it('does not bypass quantity formatting or plural selection', () => {
		for (const catalog of catalogs) {
			for (const [key, value] of Object.entries(catalog)) {
				const numberInputs = Array.isArray(value)
					? declarations(catalog, key).flatMap(
							(declaration) =>
								declaration.match(/=\s*([A-Za-z][A-Za-z0-9]*):\s*number\b/)?.slice(1) ?? []
						)
					: [];
				for (const message of renderedMessages(value)) {
					expect(message, `${key} interpolates a raw quantity`).not.toMatch(rawQuantityInput);
					for (const input of numberInputs) {
						expect(message, `${key} interpolates raw ${input}`).not.toContain(`{${input}}`);
					}
				}
			}
		}
		for (const [key, value] of Object.entries(enMessages)) {
			const messageDeclarations = Array.isArray(value) ? declarations(enMessages, key) : [];
			for (const message of renderedMessages(value)) {
				if (!pluralizedEnglishNoun.test(message)) continue;
				expect(
					messageDeclarations.some((declaration) => declaration.includes(': plural')),
					`${key} uses a fixed noun form for a formatted quantity`
				).toBe(true);
			}
		}
	});

	it('renders singular count grammar across the app', () => {
		expect(countBearingKeys.length).toBeGreaterThanOrEqual(40);
		for (const key of countBearingKeys) {
			for (const [locale, catalog] of [
				['en', enMessages],
				['fi', fiMessages]
			] as const) {
				// Some Finnish messages legitimately keep one noun form for every count
				// (numeral + singular case), so only declared-distinct variants must differ.
				if (new Set(renderedMessages((catalog as Catalog)[key])).size < 2) continue;
				const singular = renderCounts(key, 1, locale);
				const plural = renderCounts(key, 2, locale);
				// Digits stripped: a broken plural selection would still differ by the number alone.
				expect(singular.replaceAll('1', ''), `${key} (${locale})`).not.toBe(
					plural.replaceAll('2', '')
				);
			}
			expect(renderCounts(key, 1, 'en'), `${key} pluralizes a count of one`).not.toMatch(
				pluralCountedNounAfterOne
			);
		}
	});

	it('renders representative singular counts verbatim', () => {
		expect(m.students_showing({ shown: 1, total: 1 }, { locale: 'en' })).toBe(
			'Showing 1 of 1 student'
		);
		expect(m.grading_queue_send_ready({ count: 1 }, { locale: 'en' })).toBe(
			'Send 1 ready assessment to A+'
		);
		expect(m.composer_files_summary({ files: 1, comments: 1 }, { locale: 'en' })).toBe(
			'1 file in document · 1 comment'
		);
		expect(m.rubrics_validation_limit_categories({ max: 1 }, { locale: 'en' })).toBe(
			'Use at most 1 category.'
		);
		expect(m.students_showing({ shown: 1, total: 1 }, { locale: 'fi' })).toBe(
			'Näytetään 1 / 1 opiskelija'
		);
		expect(m.grading_queue_send_ready({ count: 1 }, { locale: 'fi' })).toBe(
			'Lähetä 1 valmis arvostelu A+:aan'
		);
		expect(m.composer_files_summary({ files: 1, comments: 1 }, { locale: 'fi' })).toBe(
			'Dokumentissa 1 tiedosto ja 1 kommentti'
		);
		expect(m.rubrics_validation_limit_categories({ max: 1 }, { locale: 'fi' })).toBe(
			'Käytä enintään 1 kategoria.'
		);
	});

	it('formats numbers, dates, and relative times for the requested locale', () => {
		const enNumber = new Intl.NumberFormat('en').format(1000);
		const fiNumber = new Intl.NumberFormat('fi').format(1000);
		const timestamp = Date.UTC(2025, 0, 2, 23, 30);
		const timeZone = 'Europe/Helsinki';

		expect(m.code_tree_comment_count({ count: 1000 }, { locale: 'en' })).toBe(
			`${enNumber} comments`
		);
		expect(m.code_tree_comment_count({ count: 1000 }, { locale: 'fi' })).toBe(
			`${fiNumber} kommenttia`
		);
		for (const locale of ['en', 'fi'] as const) {
			const formattedDate = new Intl.DateTimeFormat(locale, {
				year: 'numeric',
				month: 'short',
				day: 'numeric',
				timeZone
			}).format(timestamp);
			expect(m.rubrics_updated({ date: timestamp, timeZone }, { locale })).toContain(formattedDate);
			expect(m.feedback_graded_on({ date: timestamp, timeZone }, { locale })).toContain(
				formattedDate
			);
		}
		expect(m.nav_saved_ago({ duration: -2, unit: 'minute' }, { locale: 'en' })).toContain('2 min');
		expect(m.nav_saved_ago({ duration: -2, unit: 'minute' }, { locale: 'fi' })).toContain('2 min');
	});
});
