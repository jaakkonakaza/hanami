import { building, dev } from '$app/env';
import {
	ALLOW_INSECURE_HTTP,
	APLUS_URL as configuredAplusUrl,
	BACKEND_URL as configuredBackendUrl,
	COOKIE_SECURE,
	DOCS_URL as configuredDocsUrl,
	FRONTEND_SERVICE_SECRET as configuredFrontendServiceSecret,
	GITHUB_URL as configuredGithubUrl,
	HANAMI_VERSION,
	LICENSE_URL as configuredLicenseUrl,
	LTI_ALLOW_WEAK_SECRET,
	LTI_CONSUMER_KEY as configuredLtiConsumerKey,
	LTI_CONSUMER_SECRET as configuredLtiConsumerSecret,
	LTI_LAUNCH_URL as configuredLtiLaunchUrl,
	PRIVACY_CONTROLLER_CONTACT as configuredPrivacyControllerContact,
	PRIVACY_CONTROLLER_NAME as configuredPrivacyControllerName
} from '$app/env/private';
import pkg from '../../../package.json';

const weakSecrets = new Set([
	'hanami-secret',
	'hanami',
	'change-me',
	'changeme',
	'secret',
	'password',
	'test-course-lti-signing-secret-development-only',
	'test-course-frontend-service-secret'
]);

export const BACKEND_URL = origin(configuredBackendUrl || 'http://localhost:8088', 'BACKEND_URL');
export const FRONTEND_SERVICE_SECRET = configuredFrontendServiceSecret;
export const LTI_CONSUMER_KEY = configuredLtiConsumerKey;
export const LTI_CONSUMER_SECRET = configuredLtiConsumerSecret;
export const LTI_LAUNCH_URL = configuredLtiLaunchUrl;
export const GITHUB_URL = externalUrl(
	configuredGithubUrl || 'https://github.com/jaakkonakaza/hanami',
	'GITHUB_URL'
);
export const DOCS_URL = configuredDocsUrl ? externalUrl(configuredDocsUrl, 'DOCS_URL') : '';
export const LICENSE_URL = configuredLicenseUrl
	? externalUrl(configuredLicenseUrl, 'LICENSE_URL')
	: `${GITHUB_URL}/blob/main/LICENSE`;
export const APP_VERSION = (HANAMI_VERSION ?? '').trim() || pkg.version;
export const APLUS_URL = configuredAplusUrl ? origin(configuredAplusUrl, 'APLUS_URL') : '';
export const PRIVACY_CONTROLLER_NAME = (configuredPrivacyControllerName ?? '').trim();
const privacyControllerContact = (configuredPrivacyControllerContact ?? '').trim();
const privacyControllerContactUrl = URL.parse(privacyControllerContact);
export const PRIVACY_CONTROLLER_CONTACT =
	privacyControllerContactUrl?.protocol === 'http:' ||
	privacyControllerContactUrl?.protocol === 'https:'
		? externalUrl(privacyControllerContact, 'PRIVACY_CONTROLLER_CONTACT')
		: privacyControllerContact;

if ((LTI_CONSUMER_KEY === '') !== (LTI_CONSUMER_SECRET === '')) {
	throw new Error('LTI_CONSUMER_KEY and LTI_CONSUMER_SECRET must be configured together');
}
if (LTI_CONSUMER_KEY && !APLUS_URL) {
	throw new Error('APLUS_URL is required when LTI sign-in is enabled');
}
if (!LTI_CONSUMER_KEY && LTI_LAUNCH_URL) {
	throw new Error('LTI_LAUNCH_URL requires LTI sign-in credentials');
}
if (
	LTI_CONSUMER_SECRET &&
	!LTI_ALLOW_WEAK_SECRET &&
	(Buffer.byteLength(LTI_CONSUMER_SECRET, 'utf8') < 32 ||
		weakSecrets.has(LTI_CONSUMER_SECRET.toLowerCase()))
) {
	throw new Error(
		'LTI_CONSUMER_SECRET must contain at least 32 UTF-8 bytes and must not use a known development value'
	);
}
if (LTI_LAUNCH_URL) {
	const url = absoluteHttpUrl(LTI_LAUNCH_URL, 'LTI_LAUNCH_URL');
	if (url.username || url.password || url.search || url.hash || url.pathname !== '/lti/launch') {
		throw new Error('LTI_LAUNCH_URL must identify the LTI launch endpoint');
	}
}
// The dev server and the build run with the repository's published development
// credential. Anything that serves real requests must hold a private value.
if (!dev && !building && weakSecrets.has(FRONTEND_SERVICE_SECRET.toLowerCase())) {
	throw new Error('FRONTEND_SERVICE_SECRET must not use a known development value');
}
// The dev server and the build run without deployment configuration. Anything
// that serves the privacy page to students must name a controller on it.
if (!dev && !building && (!PRIVACY_CONTROLLER_NAME || !PRIVACY_CONTROLLER_CONTACT)) {
	throw new Error(
		'PRIVACY_CONTROLLER_NAME and PRIVACY_CONTROLLER_CONTACT must name the party responsible for personal data in this deployment'
	);
}

export function cookieSecure(url: URL): boolean {
	if (COOKIE_SECURE === 'true') return true;
	if (url.protocol === 'https:') return true;
	if (url.protocol === 'http:' && (ALLOW_INSECURE_HTTP || isLoopbackHostname(url.hostname))) {
		return false;
	}
	throw new Error('HTTP session cookies require an explicit local-development opt-in');
}

function isLoopbackHostname(hostname: string): boolean {
	if (hostname === 'localhost' || hostname.endsWith('.localhost') || hostname === '[::1]')
		return true;
	if (!/^127(?:\.[0-9]{1,3}){3}$/.test(hostname)) return false;
	return hostname.split('.').every((part) => Number(part) <= 255);
}

function origin(value: string, name: string): string {
	const url = absoluteHttpUrl(value, name);
	if (
		url.username ||
		url.password ||
		url.search ||
		url.hash ||
		(url.pathname !== '/' && url.pathname !== '')
	) {
		throw new Error(`${name} must be an HTTP(S) origin`);
	}
	return url.origin;
}

function externalUrl(value: string, name: string): string {
	const url = absoluteHttpUrl(value, name);
	if (url.username || url.password) throw new Error(`${name} must not contain user information`);
	return url.toString();
}

function absoluteHttpUrl(value: string, name: string): URL {
	const url = new URL(value);
	if (url.protocol !== 'http:' && url.protocol !== 'https:') {
		throw new Error(`${name} must use HTTP or HTTPS`);
	}
	return url;
}
