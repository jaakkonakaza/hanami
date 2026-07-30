import { SvelteSet } from 'svelte/reactivity';

export type SessionEvent = 'invalid-session' | 'session-changed' | 'signed-out';
type SessionEventListener = (event: SessionEvent) => void;
type SessionChannel = Pick<
	BroadcastChannel,
	'addEventListener' | 'close' | 'postMessage' | 'removeEventListener'
>;

export class SessionEvents {
	readonly #channel: SessionChannel | null;
	readonly #listeners = new SvelteSet<SessionEventListener>();
	readonly #receive = (event: MessageEvent<unknown>) => {
		if (
			event.data !== 'invalid-session' &&
			event.data !== 'session-changed' &&
			event.data !== 'signed-out'
		)
			return;
		for (const listener of this.#listeners) listener(event.data);
	};

	constructor(channel: SessionChannel | null = createBrowserChannel()) {
		this.#channel = channel;
		channel?.addEventListener('message', this.#receive);
	}

	listen(listener: SessionEventListener): () => void {
		this.#listeners.add(listener);
		return () => this.#listeners.delete(listener);
	}

	publish(event: SessionEvent): void {
		this.#channel?.postMessage(event);
	}

	dispose(): void {
		this.#listeners.clear();
		this.#channel?.removeEventListener('message', this.#receive);
		this.#channel?.close();
	}
}

function createBrowserChannel(): BroadcastChannel | null {
	return typeof BroadcastChannel === 'undefined' ? null : new BroadcastChannel('hanami-session');
}

export function createSessionEvents(): SessionEvents {
	return new SessionEvents();
}
