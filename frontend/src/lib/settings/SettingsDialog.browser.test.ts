import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import { ANNOTATION_WORKSPACE_PREFERENCE_SCOPE, EMPTY_USER_PREFERENCES } from './preferences';
import SettingsDialogHarness from './SettingsDialogHarness.svelte';
import { ToastState } from '$lib/stores/toast.svelte';

const mocks = vi.hoisted(() => ({
	saveUserPreferences: Object.assign(vi.fn(), { pending: 0 }),
	goto: vi.fn()
}));

vi.mock(import('./preferences.remote'), () => ({
	saveUserPreferences: mocks.saveUserPreferences
}));
vi.mock(import('$app/navigation'), () => ({ goto: mocks.goto }));

afterEach(() => {
	vi.restoreAllMocks();
	vi.unstubAllGlobals();
});
beforeEach(() => {
	vi.clearAllMocks();
	mocks.goto.mockResolvedValue(undefined);
});

test('the comment rail setting updates immediately and persists', async () => {
	mocks.saveUserPreferences.mockResolvedValue(undefined);
	await render(SettingsDialogHarness, {
		props: {
			preferences: EMPTY_USER_PREFERENCES,
			me: { userId: 1, username: 'teacher', fullName: 'Test Teacher', email: null }
		}
	});

	await page.getByText('Show comments in a side rail').click();
	await expect.element(page.getByTestId('comment-rail-state')).toHaveTextContent('true');
	expect(mocks.saveUserPreferences).toHaveBeenCalledWith({
		filters: { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { commentRail: true } }
	});
});

test('pointer-selection comment creation defaults on and can be disabled', async () => {
	mocks.saveUserPreferences.mockResolvedValue(undefined);
	await render(SettingsDialogHarness, {
		props: {
			preferences: {
				...EMPTY_USER_PREFERENCES,
				filters: { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { commentRail: true } }
			},
			me: { userId: 1, username: 'teacher', fullName: 'Test Teacher', email: null }
		}
	});

	await expect
		.element(page.getByTestId('pointer-selection-comments-state'))
		.toHaveTextContent('true');
	await page.getByText('Create a comment after selecting code with the pointer').click();
	await expect
		.element(page.getByTestId('pointer-selection-comments-state'))
		.toHaveTextContent('false');
	expect(mocks.saveUserPreferences).toHaveBeenCalledWith({
		filters: {
			[ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: {
				commentRail: true,
				pointerSelectionComments: false
			}
		}
	});
});

test('template collapsing defaults on and can be disabled', async () => {
	mocks.saveUserPreferences.mockResolvedValue(undefined);
	await render(SettingsDialogHarness, {
		props: {
			preferences: EMPTY_USER_PREFERENCES,
			me: { userId: 1, username: 'teacher', fullName: 'Test Teacher', email: null }
		}
	});

	await expect
		.element(page.getByTestId('collapse-template-blocks-state'))
		.toHaveTextContent('true');
	await page.getByText('Collapse template blocks').click();
	await expect
		.element(page.getByTestId('collapse-template-blocks-state'))
		.toHaveTextContent('false');
	expect(mocks.saveUserPreferences).toHaveBeenCalledWith({
		filters: {
			[ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { collapseTemplateBlocks: false }
		}
	});
});

test('Markdown mode moved to settings and updates the editor preference', async () => {
	mocks.saveUserPreferences.mockResolvedValue(undefined);
	await render(SettingsDialogHarness, {
		props: {
			preferences: EMPTY_USER_PREFERENCES,
			me: { userId: 1, username: 'teacher', fullName: 'Test Teacher', email: null }
		}
	});

	await page.getByText('Markdown mode').click();
	await expect.element(page.getByTestId('markdown-mode-state')).toHaveTextContent('true');
	expect(mocks.saveUserPreferences).toHaveBeenCalledWith({
		filters: { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { markdownMode: true } }
	});
});

test('disables preference controls while a write is pending', async () => {
	let finishSave!: () => void;
	mocks.saveUserPreferences.mockReturnValue(
		new Promise((resolve) => {
			finishSave = () => resolve(undefined);
		})
	);
	await render(SettingsDialogHarness, {
		props: {
			preferences: EMPTY_USER_PREFERENCES,
			me: { userId: 1, username: 'teacher', fullName: 'Test Teacher', email: null }
		}
	});

	await page.getByText('Show comments in a side rail').click();
	const pointerSelection = document.querySelectorAll<HTMLInputElement>('input[type="checkbox"]')[1];
	expect(pointerSelection?.disabled).toBe(true);

	finishSave();
	await vi.waitFor(() => expect(pointerSelection?.disabled).toBe(false));
});

test('restores the previous preference when persistence fails', async () => {
	mocks.saveUserPreferences.mockRejectedValueOnce(new Error('save failed'));
	await render(SettingsDialogHarness, {
		props: {
			preferences: EMPTY_USER_PREFERENCES,
			me: { userId: 1, username: 'teacher', fullName: 'Test Teacher', email: null }
		}
	});

	await page.getByText('Show comments in a side rail').click();
	await expect.element(page.getByTestId('comment-rail-state')).toHaveTextContent('false');
	await expect
		.element(page.getByRole('checkbox', { name: 'Show comments in a side rail' }))
		.toBeEnabled();
});

test('keeps the aggregate save status failed when another concurrent write succeeds', async () => {
	let rejectFirst!: (reason?: unknown) => void;
	let resolveSecond!: () => void;
	mocks.saveUserPreferences
		.mockReturnValueOnce(
			new Promise((_resolve, reject) => {
				rejectFirst = reject;
			})
		)
		.mockReturnValueOnce(
			new Promise((resolve) => {
				resolveSecond = () => resolve(undefined);
			})
		);
	await render(SettingsDialogHarness, {
		props: {
			preferences: EMPTY_USER_PREFERENCES,
			me: { userId: 1, username: 'teacher', fullName: 'Test Teacher', email: null }
		}
	});

	const themeModes = document.querySelectorAll<HTMLInputElement>('input[type="radio"]');
	themeModes[1]?.click();
	themeModes[2]?.click();
	await vi.waitFor(() => expect(mocks.saveUserPreferences).toHaveBeenCalledTimes(2));

	rejectFirst(new Error('first save failed'));
	await Promise.resolve();
	resolveSecond();

	await expect.element(page.getByTestId('preference-save-status')).toHaveTextContent('Save failed');
});

test('keeps the current session when the sign-out request does not reach the server', async () => {
	const toastError = vi.spyOn(ToastState.prototype, 'error');
	vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')));
	await render(SettingsDialogHarness, {
		props: {
			preferences: EMPTY_USER_PREFERENCES,
			me: { userId: 1, username: 'teacher', fullName: 'Test Teacher', email: null }
		}
	});

	await page.getByRole('button', { name: 'Sign out' }).click();

	await vi.waitFor(() =>
		expect(toastError).toHaveBeenCalledWith(
			'Sign-out failed',
			'Hanami could not sign you out. Check your connection and try again.'
		)
	);
	expect(mocks.goto).not.toHaveBeenCalled();
	await expect.element(page.getByRole('button', { name: 'Sign out' })).toBeEnabled();
});

test('completes browser sign-out but warns when server revocation failed', async () => {
	const toastError = vi.spyOn(ToastState.prototype, 'error');
	vi.stubGlobal(
		'fetch',
		vi
			.fn()
			.mockResolvedValue(
				Response.json(
					{ ok: false, code: 'sign_out_incomplete', requestId: 'browser-request' },
					{ status: 503 }
				)
			)
	);
	await render(SettingsDialogHarness, {
		props: {
			preferences: EMPTY_USER_PREFERENCES,
			me: { userId: 1, username: 'teacher', fullName: 'Test Teacher', email: null }
		}
	});

	await page.getByRole('button', { name: 'Sign out' }).click();

	await vi.waitFor(() =>
		expect(mocks.goto).toHaveBeenCalledWith('/', {
			invalidateAll: true
		})
	);
	expect(toastError).toHaveBeenCalledWith(
		'Server session not revoked',
		'This browser is signed out, but Hanami could not revoke the server session. It will expire automatically.'
	);
});
