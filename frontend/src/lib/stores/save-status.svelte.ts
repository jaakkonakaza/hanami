import { createContext } from 'svelte';

export type SaveStatus = 'saved' | 'unsaved' | 'saving' | 'error' | 'conflict' | 'idle';

export class SaveStatusState {
	value: SaveStatus = $state('idle');

	reset(): void {
		this.value = 'idle';
	}
}

const [getSaveStatusState, setSaveStatusState] = createContext<SaveStatusState>();

export { getSaveStatusState, setSaveStatusState };
