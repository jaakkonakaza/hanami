import { readFile } from 'node:fs/promises';

const configured = process.env.DOCS_URL;
if (!configured) throw new Error('DOCS_URL is required for the built-origin check');
const expectedUrl = new URL(configured);
const expectedOrigin = expectedUrl.origin;
const expectedPrefix = `${expectedUrl.toString().replace(/\/+$/, '')}/`;
const sitemapIndex = await readFile(new URL('../dist/sitemap-index.xml', import.meta.url), 'utf8');
const sitemap = await readFile(new URL('../dist/sitemap-0.xml', import.meta.url), 'utf8');
const built = `${sitemapIndex}\n${sitemap}`;

if (!built.includes(expectedPrefix)) {
  throw new Error(`Built documentation does not use ${expectedPrefix}`);
}
if (expectedOrigin !== 'http://localhost:3001' && built.includes('http://localhost:3001')) {
  throw new Error('Built documentation contains the local development origin');
}
