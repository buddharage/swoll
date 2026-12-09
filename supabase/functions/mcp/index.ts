// Swoll MCP server: lets Claude or Gemini read and edit your Swoll training data.
// Every query runs as the signed-in user, so row-level security limits it to their own swoll_* rows.
import 'jsr:@supabase/functions-js/edge-runtime.d.ts'

import { createMcpHandler, McpServer } from 'npm:@modelcontextprotocol/server@^2.0.0'
import { pipeline } from 'npm:@supabase/middleware@1'
import { withOAuthProtectedResource, withSupabase } from 'npm:@supabase/server@1'

import { registerTools, SERVER_INSTRUCTIONS } from './tools.ts'

Deno.serve(
  pipeline(
    [withOAuthProtectedResource(), withSupabase({ auth: 'user' })],
    async (req, { supabase }) => {
      // Edge Functions are stateless, so build a fresh server per request.
      const handler = createMcpHandler(() => {
        const server = new McpServer({ name: 'swoll', version: '0.1.0' }, { instructions: SERVER_INSTRUCTIONS })
        registerTools(server, supabase)
        return server
      })
      return handler.fetch(req)
    },
  ),
)
