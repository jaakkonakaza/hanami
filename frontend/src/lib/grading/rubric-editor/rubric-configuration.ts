import * as v from 'valibot';
import type { Rubric } from '$lib/grading/rubric-model';
import { rubricSchema } from '$lib/grading/rubric-schema';
import { diagnosticAtJsonPath, parseJsonDocument } from '$lib/components/configuration-diagnostics';
import type { ConfigurationDiagnostic } from '$lib/components/configuration-editor';
import type { JSONPath } from 'jsonc-parser';

export type RubricConfigurationValidation =
	| { valid: true; rubric: Rubric }
	| {
			valid: false;
			kind: 'json' | 'rubric';
			error: string;
			diagnostics: ConfigurationDiagnostic[];
	  };

function issueMessage(issue: v.BaseIssue<unknown>): string {
	const path =
		issue.path?.reduce((value, item) => {
			const key = item.key;
			return typeof key === 'number' ? `${value}[${key}]` : value ? `${value}.${key}` : String(key);
		}, '') || '$';
	const message = issue.message.replace(/^Invalid type:\s*/, '');
	return `${path}: ${message}`;
}

export function validateRubricConfiguration(source: string): RubricConfigurationValidation {
	const document = parseJsonDocument(source);
	if (!document.valid) {
		return {
			valid: false,
			kind: 'json',
			error: document.diagnostics[0]?.message ?? 'Invalid JSON syntax.',
			diagnostics: document.diagnostics
		};
	}

	const result = v.safeParse(rubricSchema, document.value);
	if (!result.success) {
		const issue = result.issues[0];
		const message = issueMessage(issue);
		const path = (issue.path?.map((item) => item.key) ?? []).filter(
			(key): key is string | number => typeof key === 'string' || typeof key === 'number'
		) as JSONPath;
		return {
			valid: false,
			kind: 'rubric',
			error: message,
			diagnostics: [diagnosticAtJsonPath(source, document.root, path, message)]
		};
	}

	return { valid: true, rubric: result.output };
}
