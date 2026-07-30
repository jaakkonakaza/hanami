import { createToaster } from '@skeletonlabs/skeleton-svelte';
import { createContext } from 'svelte';

export class ToastState {
	readonly toaster = createToaster({ placement: 'bottom-end' });

	error(title: string, description?: string): void {
		this.toaster.error({ title, description });
	}

	success(title: string, description?: string): void {
		this.toaster.success({ title, description });
	}

	info(title: string, description?: string): void {
		this.toaster.info({ title, description });
	}

	clear(): void {
		this.toaster.remove();
	}
}

const [getToastState, setToastState] = createContext<ToastState>();

export { getToastState, setToastState };

export function getOptionalToastState(): ToastState | null {
	try {
		return getToastState();
	} catch {
		return null;
	}
}
