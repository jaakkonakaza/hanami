import { defineConfig } from '@hey-api/openapi-ts';

export default defineConfig({
	input: '../backend/openapi/frontend.json',
	output: 'src/lib/server/generated/backend-api'
});
