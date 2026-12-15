import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  reactStrictMode: true,
  poweredByHeader: false,
  output: "standalone",
  agentRules: false,
  experimental: {
    agentUpgrade: false,
  },
};

export default nextConfig;
