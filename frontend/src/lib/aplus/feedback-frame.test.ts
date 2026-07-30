import { describe, expect, it } from 'vitest';
import { feedbackDisplayDocument } from './feedback-frame';

describe('feedbackDisplayDocument', () => {
	it('omits scripts from display-only feedback', () => {
		const document = feedbackDisplayDocument('<p>Automatic feedback</p>');

		expect(document).toContain("script-src 'none'");
		expect(document).not.toContain('<script>');
		expect(document).toContain('<html lang="und">');
	});

	it('preserves the complete Ktor feedback contract inside the sandbox', () => {
		const feedback =
			'<input type="checkbox" checked disabled><math><mrow><msup><mi>x</mi><mn>2</mn></msup></mrow></math><svg viewBox="0 0 10 10"><path d="M0,0 H10"></path></svg>';
		const document = feedbackDisplayDocument(feedback);

		expect(document).toContain(feedback);
		expect(document).toContain("default-src 'none'");
		expect(document).toContain("script-src 'none'");
	});
});
