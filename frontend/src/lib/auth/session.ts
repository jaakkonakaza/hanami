import type { UserPreferences } from '$lib/settings/preferences';

export type Me = {
	userId: number;
	username: string;
	fullName: string | null;
	email: string | null;
};

export type Session = {
	me: Me;
	preferences: UserPreferences;
};
