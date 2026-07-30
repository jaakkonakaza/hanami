import type { APIRoute } from 'astro';
import publicOpenApi from '../../../../../backend/openapi/public-v1.json?raw';

export const prerender = true;

export const GET: APIRoute = () =>
  new Response(publicOpenApi, {
    headers: { 'Content-Type': 'application/json; charset=utf-8' }
  });
