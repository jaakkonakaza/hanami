import { PRIVACY_CONTROLLER_CONTACT, PRIVACY_CONTROLLER_NAME } from '$lib/server/config';

export const csr = false;

type Controller = { name: string; contact: string; contactHref: string };

function contactHref(contact: string): string {
	return contact.startsWith('http://') || contact.startsWith('https://')
		? contact
		: `mailto:${contact}`;
}

// A deployment that serves requests always names a controller; the null case is
// the dev server and the build, which run without deployment configuration.
export function load(): { controller: Controller | null } {
	if (!PRIVACY_CONTROLLER_NAME || !PRIVACY_CONTROLLER_CONTACT) return { controller: null };
	return {
		controller: {
			name: PRIVACY_CONTROLLER_NAME,
			contact: PRIVACY_CONTROLLER_CONTACT,
			contactHref: contactHref(PRIVACY_CONTROLLER_CONTACT)
		}
	};
}
