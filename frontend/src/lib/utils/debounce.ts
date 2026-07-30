type Debounced<Args extends unknown[]> = ((...args: Args) => void) & { cancel: () => void };

export function debounced<Args extends unknown[]>(
	fn: (...args: Args) => void,
	wait: number | ((...args: Args) => number)
): Debounced<Args> {
	let timeout: ReturnType<typeof setTimeout> | undefined;
	const schedule = (...args: Args) => {
		clearTimeout(timeout);
		timeout = setTimeout(
			() => {
				timeout = undefined;
				fn(...args);
			},
			typeof wait === 'function' ? wait(...args) : wait
		);
	};
	schedule.cancel = () => {
		clearTimeout(timeout);
		timeout = undefined;
	};
	return schedule;
}
