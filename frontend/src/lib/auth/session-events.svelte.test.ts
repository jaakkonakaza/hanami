import { describe, expect, it, vi } from 'vitest';
import { SessionEvents } from './session-events.svelte';

describe('cross-tab session events', () => {
	it('propagates only owned session events and releases the channel', () => {
		let receive: ((event: MessageEvent<unknown>) => void) | undefined;
		const channel = {
			addEventListener: vi.fn((_type: string, listener: EventListener) => {
				receive = listener as (event: MessageEvent<unknown>) => void;
			}),
			removeEventListener: vi.fn(),
			postMessage: vi.fn(),
			close: vi.fn()
		};
		const events = new SessionEvents(channel);
		const listener = vi.fn();
		events.listen(listener);

		events.publish('signed-out');
		receive?.(new MessageEvent('message', { data: 'session-changed' }));
		receive?.(new MessageEvent('message', { data: 'untrusted' }));

		expect(channel.postMessage).toHaveBeenCalledExactlyOnceWith('signed-out');
		expect(listener).toHaveBeenCalledExactlyOnceWith('session-changed');
		events.dispose();
		expect(channel.removeEventListener).toHaveBeenCalledOnce();
		expect(channel.close).toHaveBeenCalledOnce();
	});

	it('propagates an invalid session to another tab over a real BroadcastChannel', async () => {
		const firstTab = new SessionEvents();
		const secondTab = new SessionEvents();
		const received = vi.fn();
		const stop = secondTab.listen(received);

		firstTab.publish('invalid-session');
		await vi.waitFor(() => expect(received).toHaveBeenCalledExactlyOnceWith('invalid-session'));

		stop();
		firstTab.dispose();
		secondTab.dispose();
	});
});
