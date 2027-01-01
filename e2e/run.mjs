// Installs the app in a new Cytoscape and uses it as a person would. Nothing reaches the internet.
//   JAVA_HOME=/path/to/jdk CYTOSCAPE=/path/to/cytoscape-unix-3.10.5 DISPLAY=:99 node e2e/run.mjs
import { execFileSync, spawn } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

import { startProxy } from "./servers.mjs";

const PROXY = 18182;
const root = path.resolve(import.meta.dirname, "..");
const shots = path.join(root, "build/e2e");
const { CYTOSCAPE, JAVA_HOME } = process.env;
const jdk = (tool, ...args) => execFileSync(path.join(JAVA_HOME, "bin", tool), args, { stdio: ["ignore", "ignore", "inherit"] });

const home = fs.mkdtempSync(path.join(os.tmpdir(), "cytoscape-automatio-"));
const config = path.join(home, "CytoscapeConfiguration");
const installed = path.join(config, "3/apps/installed");
fs.mkdirSync(installed, { recursive: true });
fs.mkdirSync(shots, { recursive: true });
const libs = path.join(root, "build/libs");
const app = fs.readdirSync(libs).find((name) => name.endsWith(".jar"));
fs.copyFileSync(path.join(libs, app), path.join(installed, app));
fs.writeFileSync(
  path.join(config, "cytoscape3.props"),
  `proxy.server.type=http\nproxy.server=127.0.0.1\nproxy.server.port=${PROXY}\n`,
);

const cert = startProxy(PROXY, home);
const trust = path.join(home, "trust.p12");
jdk("keytool", "-importcert", "-noprompt", "-alias", "test", "-file", cert, "-keystore", trust, "-storepass", "changeit");

// The driver is loaded into Cytoscape as an agent, so it sees the real window.
const classes = path.join(home, "classes");
jdk("javac", "-d", classes, path.join(root, "e2e/Drive.java"));
fs.writeFileSync(path.join(home, "manifest"), "Premain-Class: Drive\n");
const driver = path.join(home, "drive.jar");
jdk("jar", "cfm", driver, path.join(home, "manifest"), "-C", classes, ".");

// Without this file Cytoscape takes all the memory of the computer.
const options = path.join(CYTOSCAPE, "Cytoscape.vmoptions");
if (!fs.existsSync(options)) fs.writeFileSync(options, "-Xms512M\n-Xmx1500M\n-Xss5M\n");

const run = (phase) =>
  new Promise((resolve) => {
    const result = path.join(home, `${phase}.txt`);
    const child = spawn(path.join(CYTOSCAPE, "cytoscape.sh"), ["-R", "1234"], {
      cwd: home,
      detached: true,
      // Cytoscape stops when its input ends.
      stdio: ["pipe", fs.openSync(path.join(shots, `${phase}.log`), "w"), "inherit"],
      env: {
        ...process.env,
        HOME: home,
        EXTRA_JAVA_OPTS: [
          `-Duser.home=${home}`,
          `-Djavax.net.ssl.trustStore=${trust}`,
          "-Djavax.net.ssl.trustStorePassword=changeit",
          `-javaagent:${driver}=${[phase, shots, PROXY, result].join(",")}`,
        ].join(" "),
      },
    });
    const limit = setTimeout(() => process.kill(-child.pid, "SIGKILL"), 400_000);
    child.on("exit", () => {
      clearTimeout(limit);
      const text = fs.existsSync(result) ? fs.readFileSync(result, "utf8") : "No result\n";
      console.log(text);
      resolve(text.endsWith(`PASS ${phase}\n`));
    });
  });

const passed = (await run("first")) && (await run("second"));
const problems = ["first", "second"]
  .map((phase) => path.join(shots, `${phase}.log`))
  .flatMap((file) => (fs.existsSync(file) ? fs.readFileSync(file, "utf8").split("\n") : []))
  .filter((line) => /automatio/i.test(line) && /\b(WARN|ERROR)\b/.test(line));
console.log(problems.join("\n"));
fs.rmSync(home, { recursive: true });
process.exit(passed && problems.length === 0 ? 0 : 1);
