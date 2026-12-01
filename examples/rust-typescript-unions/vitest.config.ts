import { defineConfig } from "vitest/config";

export default defineConfig({
  // @flock/wirespec is a local `file:` dependency, a symlink to the built package. Inlining it makes
  // Vitest transform it instead of letting Node load it from the real path.
  resolve: {
    preserveSymlinks: true,
  },
  test: {
    include: ["client/**/*.test.ts"],
    server: {
      deps: {
        inline: ["@flock/wirespec"],
      },
    },
  },
});
