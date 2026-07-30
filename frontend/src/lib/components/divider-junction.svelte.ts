export type ColumnsResizer = {
	setFromClientX: (clientX: number) => void;
	persist: () => void;
	reset: () => void;
};

export type RowsResizer = {
	setFromClientY: (clientY: number) => void;
	persist: () => void;
	reset: () => void;
	junctionY: () => number;
};

export const JUNCTION_RADIUS = 14;

export class DividerJunction {
	columns = $state.raw<ColumnsResizer | null>(null);
	rows = $state.raw<RowsResizer | null>(null);
	hot = $state(false);

	registerColumns(resizer: ColumnsResizer): () => void {
		this.columns = resizer;
		return () => {
			if (this.columns === resizer) {
				this.columns = null;
				this.hot = false;
			}
		};
	}

	registerRows(resizer: RowsResizer): () => void {
		this.rows = resizer;
		return () => {
			if (this.rows === resizer) {
				this.rows = null;
				this.hot = false;
			}
		};
	}
}
