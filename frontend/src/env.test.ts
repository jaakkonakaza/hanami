import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import { variables } from './env';

describe('frontend environment schema', () => {
	it('requires a transport-safe frontend service secret', () => {
		expect(
			v.safeParse(
				variables.FRONTEND_SERVICE_SECRET.schema,
				'frontend-service-secret-with-at-least-32-bytes'
			).success
		).toBe(true);
		expect(
			v.safeParse(variables.FRONTEND_SERVICE_SECRET.schema, `${'x'.repeat(16)}\n${'x'.repeat(16)}`)
				.success
		).toBe(false);
		expect(v.safeParse(variables.FRONTEND_SERVICE_SECRET.schema, '界'.repeat(16)).success).toBe(
			false
		);
	});

	it('accepts only automatic or forced secure-cookie policy', () => {
		expect(v.safeParse(variables.COOKIE_SECURE.schema, '').success).toBe(true);
		expect(v.safeParse(variables.COOKIE_SECURE.schema, 'true').success).toBe(true);
		expect(v.safeParse(variables.COOKIE_SECURE.schema, 'false').success).toBe(false);
		expect(v.safeParse(variables.ALLOW_INSECURE_HTTP.schema, 'true').output).toBe(true);
		expect(v.safeParse(variables.ALLOW_INSECURE_HTTP.schema, '').output).toBe(false);
	});

	it('accepts a privacy controller contact students can actually reach', () => {
		const contact = variables.PRIVACY_CONTROLLER_CONTACT.schema;
		expect(v.safeParse(contact, 'privacy@example.test').success).toBe(true);
		expect(v.safeParse(contact, 'https://example.test/data-requests').success).toBe(true);
		expect(v.safeParse(contact, 'https://user:secret@example.test/data-requests').success).toBe(
			false
		);
		expect(v.safeParse(contact, 'ftp://example.test').success).toBe(false);
		expect(v.safeParse(contact, 'the course staff').success).toBe(false);
		expect(v.safeParse(contact, undefined).output).toBe('');
	});

	it('defaults to Helsinki and validates IANA time zones', () => {
		expect(v.safeParse(variables.PUBLIC_TIME_ZONE.schema, undefined).output).toBe(
			'Europe/Helsinki'
		);
		expect(v.safeParse(variables.PUBLIC_TIME_ZONE.schema, 'Asia/Tokyo').success).toBe(true);
		expect(v.safeParse(variables.PUBLIC_TIME_ZONE.schema, 'Helsinki').success).toBe(false);
	});
});
