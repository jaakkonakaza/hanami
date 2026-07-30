const LTI_LOGIN_PATH = /\/lti-login\/[0-9]+\/?$/;

export function safeLtiLoginUrl(value: string | null, aplusUrl: string): string | null {
	if (value === null) return null;
	try {
		const candidate = new URL(value);
		const aplus = new URL(aplusUrl);
		if (
			candidate.origin !== aplus.origin ||
			candidate.username ||
			candidate.password ||
			candidate.search ||
			candidate.hash ||
			!LTI_LOGIN_PATH.test(candidate.pathname)
		) {
			return null;
		}
		return candidate.toString();
	} catch {
		return null;
	}
}
