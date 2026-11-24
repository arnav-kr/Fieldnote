"""Fieldnote MCP stdio adapter. Android enforces the grant for every call."""
import json
import os
import socket
import sys

TOOLS = {
    "find_episodes": "Find recorded episodes in a time window.",
    "compare_windows": "Compare recorded days across two equal halves of a window.",
    "trace_sequence": "Inspect observations surrounding a matching episode.",
    "trend": "Summarize daily recorded values for a source.",
    "replay_as_of": "Return observations available at the anchor time.",
    "explore_branch": "Retrieve comparable past evenings near the anchor hour.",
}
SCHEMA = {"type": "object", "properties": {
    **{k: {"type": "integer", "description": "Unix epoch milliseconds"} for k in ("from", "to", "anchor")},
    "source": {"type": "string"}, "term": {"type": "string"},
}, "additionalProperties": False}


def handle(request):
    method = request.get("method")
    if method == "initialize":
        version = request.get("params", {}).get("protocolVersion")
        supported = ["2024-11-05", "2025-03-26", "2025-06-18", "2025-11-25"]
        return {"protocolVersion": version if version in supported else supported[-1],
                "capabilities": {"tools": {}}, "serverInfo": {"name": "fieldnote", "version": "0.1"}}
    if method == "ping":
        return {}
    if method == "tools/list":
        return {"tools": [{"name": name, "description": desc, "inputSchema": SCHEMA} for name, desc in TOOLS.items()]}
    if method == "tools/call":
        params = request["params"]
        if params["name"] not in TOOLS:
            raise ValueError("Unknown tool")
        args = params.get("arguments", {})
        call = {k: v for k, v in args.items() if k in SCHEMA["properties"]}
        call.update(operation=params["name"], token=os.environ["FIELDNOTE_TOKEN"])
        with socket.create_connection(("127.0.0.1", 43827), timeout=8) as conn:
            conn.sendall((json.dumps(call) + "\n").encode())
            result = json.loads(conn.makefile("rb").readline())
        return {"content": [{"type": "text", "text": json.dumps(result, ensure_ascii=False)}], "isError": "error" in result}
    raise KeyError(method)


if __name__ == "__main__":
    for line in sys.stdin:
        req = {}
        try:
            req = json.loads(line)
            if "id" not in req:
                continue
            reply = {"result": handle(req)}
        except Exception as exc:
            reply = {"error": {"code": -32601 if isinstance(exc, KeyError) else -32603, "message": str(exc)}}
        print(json.dumps({"jsonrpc": "2.0", "id": req.get("id"), **reply}), flush=True)
