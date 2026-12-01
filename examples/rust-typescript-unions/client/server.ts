import { spawn } from "node:child_process";
import { once } from "node:events";
import { createInterface } from "node:readline";
import { fileURLToPath } from "node:url";

const binary = fileURLToPath(
  new URL("../server/target/debug/payments-server", import.meta.url),
);

// Starts the Rust server on a free port. The server prints the address it listens on.
export const startServer = async () => {
  const server = spawn(binary, ["0"], { stdio: ["ignore", "pipe", "inherit"] });
  const address = new Promise<string>((resolve, reject) => {
    createInterface(server.stdout).on("line", (line) =>
      line.match(/http:\/\/\S+/)?.forEach(resolve),
    );
    server.on("error", reject);
    server.on("exit", (code) =>
      reject(new Error(`The server stopped with exit code ${code}`)),
    );
  });
  return {
    url: await address,
    stop: async () => {
      server.kill();
      await once(server, "exit");
    },
  };
};
