import { describe, expect, it } from 'vitest';
import { materializeCodeQuestionFiles } from './code-question-service.server';

describe('code-question multipart forwarding', () => {
	it('materializes lazy uploaded files before appending them to FormData', async () => {
		const source = 'rootProject.name = "example"\n';
		const lazyFile = {
			name: 'settings.gradle.kts',
			type: 'text/plain',
			arrayBuffer: async () => new TextEncoder().encode(source).buffer
		} as File;
		const [forwarded] = await materializeCodeQuestionFiles([lazyFile]);
		expect(forwarded).toBeInstanceOf(File);
		expect(forwarded?.name).toBe('settings.gradle.kts');
		expect(await forwarded?.text()).toBe(source);
	});
});
