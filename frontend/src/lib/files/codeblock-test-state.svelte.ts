import {
	annotationId,
	setContentFromHtml,
	setStaffOnly,
	type Annotation
} from '$lib/annotations/annotations';

/**
 * Reactive annotation state for CodeBlock browser tests. The callbacks mirror
 * host-owned content and visibility updates so tests can observe them through
 * `value` without a bound parent component.
 */
export function annotationState(initial: Annotation[] = []) {
	let annotations = $state(initial);
	return {
		get value() {
			return annotations;
		},
		set value(next: Annotation[]) {
			annotations = next;
		},
		onContentChange(id: string, content: string) {
			const annotation = annotations.find((a) => annotationId(a) === id);
			if (annotation) setContentFromHtml(annotation, content);
		},
		onStaffOnlyChange(id: string, staffOnly: boolean) {
			const annotation = annotations.find((a) => annotationId(a) === id);
			if (annotation) setStaffOnly(annotation, staffOnly);
		}
	};
}
