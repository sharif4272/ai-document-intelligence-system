import type { NextConfig } from "next";

/**
 * The UI is a client-rendered single-page app that talks to the Spring Boot API,
 * so no server-side caching features are needed here.
 */
const nextConfig: NextConfig = {
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
};

export default nextConfig;
