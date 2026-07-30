declare global {
	namespace App {
		interface Error {
			message: string;
			requestId?: string;
		}
		interface Locals {
			me: import('$lib/auth/session').Me | null;
			userPreferences: import('$lib/settings/preferences').UserPreferences | null;
		}
		interface PageData {
			navbarBack?: import('$lib/navbar/navbar').NavbarBack;
			workspaceNavbar?: import('$lib/navbar/workspace-navbar').WorkspaceNavbarViewModel;
			preferences?: import('$lib/settings/preferences').UserPreferences;
			/** Dense workspaces (review, grading) set this to drop the course tab row. */
			hideCourseTabs?: boolean;
		}
		interface PageState {
			/** Shallow-routing selection on the students list: the picked student's
			 *  id, so back/forward restore or clear the selection without leaving
			 *  the list route. */
			selectedStudentId?: number;
		}
	}
}

export {};
