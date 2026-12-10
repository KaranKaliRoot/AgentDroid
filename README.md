# AgentDroid

Headless JVM Android runtime + MCP server letting AI coding agents inspect Compose UI trees, perform UI actions, capture crashes/logs, and generate Markdown test reports without an Android emulator.

## Architecture

```
MCP Client → Node.js MCP Server (mcp-server/index.mjs) → Gradle Robolectric + Compose Test Daemon (HttpServer) → Android App
```

- **MCP Server** (`mcp-server/index.mjs`): ESM server using `@modelcontextprotocol/sdk` with stdio transport. Forwards all tool calls to the real Robolectric HTTP daemon via `fetch()`. All diagnostic logs go to stderr.

- **Daemon** (`sample-app`): Gradle-driven Robolectric test task that runs Android Compose UI tests in a headless JVM. Starts an HTTP bridge server on `http://127.0.0.1:<port>` with these endpoints:
  - `GET /ui-tree` / `POST /ui-tree` - UI tree snapshot (unmerged/merged semantics)
  - `POST /click` - Perform a click action
  - `POST /type` - Type text into an editable field
  - `POST /scroll` - Scroll the UI
  - `POST /back` - Press the system back button
  - `POST /advance_time` - Advance Robolectric time
  - `POST /crashes-and-logs` - Retrieve crashes and logs since a step
  - `POST /shutdown` - Stop the daemon session

- **MCP Tools** (registered in `mcp-server/index.mjs`):
  - `start_session` - Start a daemon session (returns immediately with status "starting"; poll `session_status` for readiness)
  - `get_ui_tree` - Get the UI tree from the daemon
  - `click` - Click a UI element (by node_id, text, or test_tag)
  - `type_text` - Type text into a UI element
  - `scroll` - Scroll the UI in a direction
  - `press_back` - Press the back button
  - `advance_time` - Advance time in milliseconds for Robolectric
  - `get_crashes_and_logs` - Get crashes and logs from the daemon
  - `generate_report` - Generate a Markdown report of the test run
  - `stop_session` - Stop the AgentDroid daemon session
  - `session_status` - Get current daemon session status
  - `connect_session` - Connect to a running daemon at a given port

## Prerequisites

- **JDK 17+** - For Gradle daemon and Robolectric tests
- **Node.js 18+** - For MCP server and E2E test
- **Android SDK** - For Compose UI testing (platform libraries)
- **Gradle Wrapper** - `gradlew` in the project root

## Quick Start

```bash
# 1. Start the MCP server
cd mcp-server
node index.mjs

# 2. In another session, call start_session
#    (project_path resolves to repo root where gradle/ lives)
#    project_path: ".."  (E:\AgentDroid\agentdroid)

# 3. Poll session_status until status = "ready"
#    (up to 180s total, 5s intervals)

# 4. Run the E2E verification
cd mcp-server && node test-e2e.mjs
```

### Running the E2E test manually

```bash
# From the mcp-server directory
node test-e2e.mjs
```

The test validates:
- **start_session** returns within 15s (no 60s SDK timeout) - non-blocking
- **tools/list** - all 10 required tools registered
- **session_status** polling works
- **Total Steps ≥ 10** in the generated report
- **Crashed Actions ≥ 1** (crash_button click should trigger a crash)

### Running from Claude Code

Use the MCP tools directly via Claude Code's tool interface:
- `start_session(project_path="..", test_class="com.agentdroid.sample.AgentDroidDaemonTest", module="sample-app")`
- `get_ui_tree(unmerged=false)` / `get_ui_tree(unmerged=true)`
- `click(test_tag="username_field")` / `click(node_id="n1")`
- `type_text(input="testuser", test_tag="username_field")`
- `scroll(direction="down")` / `scroll(direction="up")`
- `press_back()`
- `advance_time(millis=1000)`
- `get_crashes_and_logs(since_step=0)`
- `generate_report(app_name="AgentDroid Sample App")`
- `stop_session()`
- `session_status()`

## Project Structure

```
agentdroid/
├── mcp-server/              # Node.js MCP server (ESM, stdio transport)
│   ├── index.mjs            # Main server with 11 MCP tools
│   └── test-e2e.mjs         # Minimal E2E verification test
│
├── sample-app/              # Android Compose UI test app
│   ├── src/main/            # App source (Compose UI)
│   └── src/test/            # Unit tests (Robolectric + Compose)
│       └── kotlin/          # UiTreeWalker.kt, ActionDispatcher.kt
│
├── runtime/                 # Runtime support classes
│   └── ...                  # UiNode, UiTree, CrashLogTrap, etc.
│
├── build.gradle.kts         # Project-level build config
├── settings.gradle.kts
├── gradle/                  # Gradle wrapper
└── README.md                # This file
```

## Key Source Files

### UiTreeWalker.kt
- Walks the Compose UI semantics tree using direct APIs (zero reflection)
- `safeGet` extension prevents `Key not present: AccessibilityKey: TestTag` exceptions
- Recursive traversal discovers full UI tree (was only finding root+4 children)
- `isMeaningful()` properly identifies nodes with testTag, text, contentDescription, clickable/editable state

### ActionDispatcher.kt
- Consistent `walk(true, step)` across all action methods (executeClick/executeType/executeScroll)
- `findTarget()` reads `useUnmergedTree` from payload, defaults to `false` matching walk behavior
- Fixes testTag lookup mismatch between exploration and execution phases

### mcp-server/index.mjs
- 11 MCP tools registered via `@modelcontextprotocol/sdk`
- Stdio server transport forwarding to Robolectric HTTP daemon
- ESM with `import` syntax
- Session state management (`idle` → `starting` → `ready` → `failed`)

### test-e2e.mjs
- Minimal E2E verification (15s start_session timeout, 10 required tools, Total Steps ≥ 10, Crashed Actions ≥ 1)
- Uses `stderr: "inherit"` for visible daemon logs
- Polls `session_status` every 5s (up to 180s total)
- Drives full test flow: login → type_text → click → add_note → crash_button → settings → generate_report → stop_session
- Validates report: Total Steps ≥ 10, Crashed Actions ≥ 1