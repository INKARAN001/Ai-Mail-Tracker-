import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import tailwindcss from "@tailwindcss/vite";

// In development the API runs on :8080. Proxying /api keeps the browser on one origin,
// so the session cookie and the Google OAuth callback both work on http://localhost:5173.
// changeOrigin stays false so Spring sees Host: localhost:5173 and builds the right redirect URI.
export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    proxy: {
      "/api": { target: "http://localhost:8080", changeOrigin: false },
    },
  },
});
