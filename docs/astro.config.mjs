// @ts-check
import { defineConfig } from 'astro/config';
import { unified } from '@astrojs/markdown-remark';
import starlight from '@astrojs/starlight';
import starlightOpenAPI, { createOpenAPISidebarGroup } from 'starlight-openapi';
import starlightLinksValidator from 'starlight-links-validator';

const docsUrl = new URL(process.env.DOCS_URL ?? 'http://localhost:3001');
const docsBase = docsUrl.pathname.replace(/\/+$/, '') || '/';
const withBase = (path) => `${docsBase === '/' ? '' : docsBase}${path}`;
const publicApiSidebar = createOpenAPISidebarGroup();

function remarkBaseLinks() {
  return (tree) => {
    const visit = (node) => {
      if (
        (node.type === 'link' || node.type === 'definition') &&
        typeof node.url === 'string' &&
        node.url.startsWith('/')
      ) {
        node.url = withBase(node.url);
      }
      if (Array.isArray(node.children)) node.children.forEach(visit);
    };
    visit(tree);
  };
}

export default defineConfig({
  site: docsUrl.origin,
  base: docsBase,
  markdown: {
    processor: unified({ remarkPlugins: [remarkBaseLinks] })
  },
  integrations: [
    starlight({
      title: 'Hanami',
      titleDelimiter: '·',
      description: 'Code feedback and grading for courses on the A+ LMS.',
      logo: {
        light: './src/assets/hanami-header-light.svg',
        dark: './src/assets/hanami-header-dark.svg',
        replacesTitle: true
      },
      customCss: ['./src/styles/custom.css'],
      components: {
        Head: './src/components/Head.astro'
      },
      plugins: [
        starlightLinksValidator({
          errorOnRelativeLinks: false,
          errorOnLocalLinks: false,
          exclude: [withBase('/reference/kotlin/**'), withBase('/reference/openapi/**')],
          sameSitePolicy: 'validate'
        }),
        starlightOpenAPI([
          {
            base: 'reference/openapi',
            schema: '../backend/openapi/public-v1.json',
            sidebar: {
              collapsed: true,
              group: publicApiSidebar,
              label: 'OpenAPI reference',
              operations: { badges: true, labels: 'summary' }
            },
            snippets: { operation: false }
          }
        ])
      ],
      sidebar: [
        { label: 'Introduction', slug: 'introduction' },
        {
          label: 'Guides',
          items: [
            { label: 'For teachers', slug: 'guides/teachers' },
            { label: 'For assistants', slug: 'guides/assistants' },
            { label: 'Code questions', slug: 'guides/code-questions' }
          ]
        },
        {
          label: 'Administration',
          items: [
            { label: 'Deployment', slug: 'administration/deployment' },
            { label: 'Course configuration', slug: 'administration/course-configuration' },
            { label: 'Manual grading', slug: 'administration/manual-grading' },
            { label: 'Sign-in and LTI', slug: 'administration/sign-in-lti' },
            { label: 'Security model', slug: 'administration/security-model' }
          ]
        },
        {
          label: 'Development',
          items: [
            { label: 'Getting started', slug: 'development/getting-started' },
            { label: 'Local A+', slug: 'development/local-aplus' },
            { label: 'Architecture', slug: 'development/architecture' },
            { label: 'Testing', slug: 'development/testing' },
            { label: 'Persistence benchmark', slug: 'development/performance-benchmark' }
          ]
        },
        {
          label: 'Reference',
          items: [
            { label: 'Environment variables', slug: 'reference/environment-variables' },
            { label: 'Course settings JSON API', slug: 'reference/course-settings-api' },
            { label: 'Backend API', slug: 'reference/backend-api' },
            publicApiSidebar,
            { label: 'Kotlin API reference', link: withBase('/reference/kotlin/') }
          ]
        }
      ]
    })
  ]
});
