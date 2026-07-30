import { createContext } from 'svelte';

export class TokenGateState {
	show = $state(false);
}

const [useTokenGate, setTokenGate] = createContext<TokenGateState>();

export { useTokenGate };

export function createTokenGate(): TokenGateState {
	return setTokenGate(new TokenGateState());
}
