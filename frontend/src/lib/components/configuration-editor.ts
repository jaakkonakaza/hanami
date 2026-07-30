export type ConfigurationDiagnostic = {
	from: number;
	to: number;
	message: string;
	severity?: 'error' | 'warning' | 'info';
};

export type ConfigurationValidation<T> =
	| { valid: true; value: T }
	| { valid: false; error: string; diagnostics?: ConfigurationDiagnostic[] };

export type ConfigurationFormat = {
	language: string;
	contentType: string;
	accept: Record<string, string[]>;
};

export const JSON_CONFIGURATION_FORMAT: ConfigurationFormat = {
	language: 'json',
	contentType: 'application/json',
	accept: { 'application/json': ['.json'] }
};

export const SEMICOLON_CSV_CONFIGURATION_FORMAT: ConfigurationFormat = {
	language: 'csv',
	contentType: 'text/csv;charset=utf-8',
	accept: { 'text/csv': ['.csv'], 'text/plain': ['.csv'] }
};

export const SARIF_CONFIGURATION_FORMAT: ConfigurationFormat = {
	language: 'json',
	contentType: 'application/sarif+json',
	accept: { 'application/sarif+json': ['.sarif', '.json'], 'application/json': ['.json'] }
};

export type ConfigurationEditorMessages = {
	valid: string;
	validating: string;
	unsaved: string;
	restore?: string;
	download: string;
	save: string;
	saveFailed: string;
	upload?: string;
	importFailed?: string;
	close?: string;
	syncConflict?: string;
	reloadFromModel?: string;
	applyToModel?: string;
};

export type ConfigurationEditorActionState = {
	source: string;
	valid: boolean;
	pending: boolean;
	saving: boolean;
};
