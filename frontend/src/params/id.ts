import type { ParamMatcher } from '@sveltejs/kit';

/** Positive safe-integer ids keep literal sibling routes distinct from resource routes. */
export const match: ParamMatcher = (param) =>
	/^[1-9]\d*$/.test(param) && Number.isSafeInteger(Number(param));
