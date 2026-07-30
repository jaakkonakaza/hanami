export const FEEDBACK_FRAME_SANDBOX = 'allow-popups allow-popups-to-escape-sandbox';

export function feedbackDisplayDocument(feedback: string): string {
	return `<!doctype html>
<html lang="und">
<head>
<meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src http: https: data:; style-src 'unsafe-inline'; script-src 'none'">
<meta name="referrer" content="no-referrer">
<style>
:root { color-scheme: light; font-family: system-ui, sans-serif; }
body { margin: 0; padding: 1rem; color: #111827; overflow-wrap: anywhere; }
img { max-width: 100%; height: auto; }
pre { overflow: auto; }
table { max-width: 100%; border-collapse: collapse; }
</style>
</head>
<body>
<main id="feedback-root">${feedback}</main>
</body>
</html>`;
}
