import { createContext, onMount } from 'svelte';
import type { WorkspaceNavbarLiveController } from './workspace-navbar';

export class WorkspaceNavbarTarget {
	#controller = $state.raw<WorkspaceNavbarLiveController | null>(null);

	get controller(): WorkspaceNavbarLiveController | null {
		return this.#controller;
	}

	connect(controller: WorkspaceNavbarLiveController): () => void {
		this.#controller = controller;
		return () => {
			if (this.#controller === controller) this.#controller = null;
		};
	}
}

const [getWorkspaceNavbarTarget, setWorkspaceNavbarTarget] = createContext<WorkspaceNavbarTarget>();

export function provideWorkspaceNavbarTarget(): WorkspaceNavbarTarget {
	return setWorkspaceNavbarTarget(new WorkspaceNavbarTarget());
}

export function optionalWorkspaceNavbarTarget(): WorkspaceNavbarTarget | null {
	try {
		return getWorkspaceNavbarTarget();
	} catch {
		return null;
	}
}

export function useWorkspaceNavbarController(controller: WorkspaceNavbarLiveController): void {
	const target = optionalWorkspaceNavbarTarget();
	if (!target) return;
	onMount(() => target.connect(controller));
}
