<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { expect } from 'storybook/test';
	import EditorStoryHarness from './EditorStoryHarness.svelte';

	const formatted = `
		<h2>Queue setup</h2>
		<p>The early return handles an <strong>empty input</strong> without entering the loop.</p>
		<ul><li>Add one test for duplicate edges.</li><li>Explain the runtime complexity.</li></ul>
	`;
	const code = `
		<p>Extract this condition into a helper:</p>
		<pre><code class="language-kotlin">if (distance &lt; currentDistance) {
    queue.add(next)
}</code></pre>
	`;
	const math = `<p>Euler's identity: <span data-hanami-math="inline" data-latex="e^{i\\pi}+1=0"></span></p><div data-hanami-math="block" data-latex="\\frac{a}{b}=c"></div>`;
	const allFormatting = `
		<h1>Pathfinding review</h1>
		<h2>What works well</h2>
		<p>Starting from the <strong>queue</strong> makes the main loop easy to follow. The tests cover <em>an empty graph</em>, and the <code>distance</code> map is <u>updated before each enqueue</u>. The <s>recursive draft</s> queue-based version is easier to trace. See the <a href="https://example.com/algorithm-notes">algorithm notes</a>.</p>
		<ul><li>Variable names match the algorithm.</li><li>Each helper does one job.</li></ul>
		<ol><li>Handle an empty graph first.</li><li>Add the start node to the queue.</li></ol>
		<blockquote><p>Every node in the queue must already have a distance.</p></blockquote>
		<h3>Detailed note</h3>
		<p>Update the distance before adding the node.<br>A reader can then verify the invariant on the next line.</p>
		<hr>
		<p>The relaxation step is:</p>
		<pre><code class="language-kotlin">if (candidate &lt; distance[next]) {
    distance[next] = candidate
    queue.add(next)
}</code></pre>
		<p>Its running time is <span data-hanami-math="inline" data-latex="O((V+E)\\log V)"></span>.</p>
		<div data-hanami-math="block" data-latex="d(v)=\\min_{(u,v)\\in E}(d(u)+w(u,v))"></div>
	`;

	const { Story } = defineMeta({
		title: 'Editor/Comment editor',
		component: EditorStoryHarness,
		tags: ['autodocs'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'Comment editor used in reviews and grading. It supports headings, emphasis, links, lists, quotes, code, math, and a Markdown source preference.'
				}
			}
		}
	});
</script>

<Story name="All formatting" args={{ content: allFormatting }} tags={['visual']} />

<Story name="Formatted comment" asChild>
	<EditorStoryHarness content={formatted} />
</Story>

<Story name="Staff-only actions" asChild>
	<EditorStoryHarness
		content="<p>Internal note for the grading team.</p>"
		allowStaffOnly
		staffOnly
	/>
</Story>

<Story name="Code block" asChild>
	<EditorStoryHarness content={code} />
</Story>

<Story name="Markdown source" asChild>
	<EditorStoryHarness content={formatted} markdown />
</Story>

<Story name="Math" asChild>
	<EditorStoryHarness content={math} />
</Story>

<Story
	name="Insert math interaction"
	args={{ content: '<p>Complexity: </p>' }}
	tags={['interactive']}
	play={async ({ canvas, userEvent }) => {
		await userEvent.click(await canvas.findByLabelText('Write a comment…'));
		await userEvent.click(canvas.getByRole('button', { name: 'Insert math' }));
		const source = await canvas.findByRole('textbox', { name: 'LaTeX source' });
		await userEvent.type(source, 'O(n \\log n)');
		await expect(source).toHaveValue('O(n \\log n)');
	}}
/>
