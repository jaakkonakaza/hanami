import { defineEnvVars } from '@sveltejs/kit/env';
import * as v from 'valibot';

const optionalString = (fallback = '') => v.optional(v.string(), fallback);
const httpUrl = v.pipe(
	v.string(),
	v.url(),
	// Valibot runs every action in a pipe, so this check also sees values that
	// `v.url()` already rejected and must not construct a URL unconditionally.
	v.check((value) => {
		const protocol = URL.parse(value)?.protocol;
		return protocol === 'http:' || protocol === 'https:';
	}, 'must use HTTP or HTTPS')
);
const optionalHttpUrl = (fallback: string) =>
	v.optional(v.union([v.literal(''), httpUrl]), fallback);
const externalHttpUrl = v.pipe(
	httpUrl,
	v.check((value) => {
		const url = URL.parse(value);
		return url !== null && !url.username && !url.password;
	}, 'must not contain user information')
);
const timeZone = v.pipe(
	optionalString('Europe/Helsinki'),
	v.check((value) => {
		try {
			Intl.DateTimeFormat('en', { timeZone: value }).resolvedOptions();
			return true;
		} catch {
			return false;
		}
	}, 'must be a valid IANA time zone')
);
const privacyControllerContact = v.optional(
	v.union(
		[v.literal(''), v.pipe(v.string(), v.email()), externalHttpUrl],
		'must be an email address or an HTTP(S) URL'
	),
	''
);
const frontendServiceSecret = v.pipe(
	v.string(),
	v.regex(/^[\x21-\x7E]+$/, 'must contain only visible ASCII characters'),
	v.check(
		(value) => new TextEncoder().encode(value).byteLength >= 32,
		'must contain at least 32 UTF-8 bytes'
	)
);

export const variables = defineEnvVars({
	BACKEND_URL: {
		schema: optionalHttpUrl('http://localhost:8088'),
		description: 'Ktor origin used by server-side feature clients'
	},
	FRONTEND_SERVICE_SECRET: {
		schema: frontendServiceSecret,
		description: 'Visible ASCII credential shared only by SvelteKit and Ktor'
	},
	GITHUB_URL: { schema: optionalHttpUrl('https://github.com/jaakkonakaza/hanami') },
	DOCS_URL: { schema: optionalHttpUrl('') },
	LICENSE_URL: { schema: optionalHttpUrl('') },
	HANAMI_VERSION: { schema: optionalString() },
	// Both privacy controller variables accept an empty value here so the dev
	// server and the build can run unconfigured. `lib/server/config.ts` rejects
	// an empty value once the app serves requests outside development.
	PRIVACY_CONTROLLER_NAME: {
		schema: optionalString(),
		description: 'Legal name of the party responsible for personal data in this deployment'
	},
	PRIVACY_CONTROLLER_CONTACT: {
		schema: privacyControllerContact,
		description: 'Email address or URL where students reach that party about their data'
	},
	PUBLIC_TIME_ZONE: {
		public: true,
		schema: timeZone,
		description: 'IANA time zone used for user-visible dates and times'
	},
	APLUS_URL: { schema: optionalHttpUrl('') },
	LTI_CONSUMER_KEY: { schema: optionalString() },
	LTI_CONSUMER_SECRET: { schema: optionalString() },
	LTI_LAUNCH_URL: { schema: optionalHttpUrl('') },
	LTI_ALLOW_WEAK_SECRET: {
		schema: v.pipe(
			optionalString('false'),
			v.picklist(['', 'true', 'false']),
			v.transform((value) => value === 'true')
		)
	},
	ALLOW_INSECURE_HTTP: {
		schema: v.pipe(
			optionalString('false'),
			v.picklist(['', 'true', 'false']),
			v.transform((value) => value === 'true')
		)
	},
	COOKIE_SECURE: { schema: v.pipe(optionalString(), v.picklist(['', 'true'])) }
});
