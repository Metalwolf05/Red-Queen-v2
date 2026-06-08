"""
hermes_server.py — Red Queen Desktop Bridge v3.0
Connects your Android Red Queen app to your Hermes desktop AI agent.
Supports Anthropic Claude (cloud) AND Ollama local models (offline).

SETUP:
  pip install flask flask-cors anthropic python-telegram-bot
  python hermes_server.py

ENVIRONMENT VARIABLES:
  BACKEND              — "ollama" or "anthropic" (default: "anthropic")
  ANTHROPIC_API_KEY    — Required for anthropic backend
  OLLAMA_URL           — Ollama server URL (default: "http://localhost:11434")
  OLLAMA_MODEL         — Ollama model name (default: "redqueen")
  TELEGRAM_BOT_TOKEN   — Optional: your Telegram bot token from @BotFather
  TELEGRAM_CHAT_ID     — Optional: authorized Telegram chat ID (for private access)

QUICK START (Offline with Ollama):
  set BACKEND=ollama
  python hermes_server.py

Then enter your desktop's local IP in the Android app Settings screen.
"""

import os
import json
import threading
import time
import urllib.request
import urllib.error
from flask import Flask, request, jsonify
from flask_cors import CORS
import anthropic

app = Flask(__name__)
CORS(app)

# ═══════════════════════════════════════════════════════
# CONFIGURATION
# ═══════════════════════════════════════════════════════

# Backend selection: "anthropic" or "ollama"
BACKEND = os.environ.get("BACKEND", "anthropic").lower().strip()

# Anthropic config
ANTHROPIC_API_KEY = os.environ.get("ANTHROPIC_API_KEY", "")
ANTHROPIC_MODEL = os.environ.get("MODEL", "claude-sonnet-4-20250514")
MAX_TOKENS = int(os.environ.get("MAX_TOKENS", "1000"))

# Ollama config (OpenAI-compatible endpoint)
OLLAMA_URL = os.environ.get("OLLAMA_URL", "http://localhost:11434")
OLLAMA_MODEL = os.environ.get("OLLAMA_MODEL", "redqueen")

# Telegram config
TELEGRAM_BOT_TOKEN = os.environ.get("TELEGRAM_BOT_TOKEN", "")
TELEGRAM_CHAT_ID = os.environ.get("TELEGRAM_CHAT_ID", "0")

# Init Anthropic client (lazily created/recreated on switch)
anthropic_client = None

def _init_anthropic_client():
    """Create or recreate the Anthropic client from current API key."""
    global anthropic_client
    if ANTHROPIC_API_KEY:
        anthropic_client = anthropic.Anthropic(api_key=ANTHROPIC_API_KEY)
    else:
        anthropic_client = None

if BACKEND == "anthropic":
    _init_anthropic_client()

# Active model display name
ACTIVE_MODEL = ANTHROPIC_MODEL if BACKEND == "anthropic" else OLLAMA_MODEL


def switch_backend(target: str, model: str = None) -> tuple:
    """
    Switch the active backend at runtime, optionally changing the model too.
    Usage: switch_backend("ollama") or switch_backend("ollama", "llama3")
    Returns (success_message, is_error).
    """
    global BACKEND, ACTIVE_MODEL, OLLAMA_MODEL, ANTHROPIC_MODEL
    global anthropic_client, conversation_history, message_count

    target = target.lower().strip()
    if target not in ("ollama", "anthropic"):
        return (f"Invalid backend '{target}'. Use 'ollama' or 'anthropic'.", True)

    model_changed = False
    if model:
        model = model.strip()
        if target == "ollama" and model != OLLAMA_MODEL:
            OLLAMA_MODEL = model
            model_changed = True
        elif target == "anthropic" and model != ANTHROPIC_MODEL:
            ANTHROPIC_MODEL = model
            model_changed = True

    # If only the model changed (same backend), just update ACTIVE_MODEL
    if target == BACKEND and model_changed:
        old_model = ACTIVE_MODEL
        ACTIVE_MODEL = ANTHROPIC_MODEL if BACKEND == "anthropic" else OLLAMA_MODEL
        print(f"[SWITCH] Model changed: {old_model} → {ACTIVE_MODEL}")
        return (f"Model updated to {ACTIVE_MODEL}.\n"
                f"Backend remains {BACKEND.upper()}. No history purge needed.", False)

    if target == BACKEND and not model_changed:
        return (f"Backend is already set to {BACKEND.upper()} with model {ACTIVE_MODEL}. No change needed.", False)

    # Pre-flight validation
    if target == "ollama":
        try:
            r = urllib.request.urlopen(f"{OLLAMA_URL.rstrip('/')}/api/tags", timeout=5)
            if r.status != 200:
                return (f"Ollama server at {OLLAMA_URL} returned status {r.status}.", True)
        except Exception as e:
            return (f"Cannot reach Ollama at {OLLAMA_URL}. Is it running? Error: {e}", True)

    elif target == "anthropic":
        if not ANTHROPIC_API_KEY:
            return ("Anthropic backend requires ANTHROPIC_API_KEY to be set.", True)
        _init_anthropic_client()
        if anthropic_client is None:
            return ("Failed to initialize Anthropic client with the configured API key.", True)

    # Perform the switch
    old_backend = BACKEND
    BACKEND = target
    ACTIVE_MODEL = ANTHROPIC_MODEL if BACKEND == "anthropic" else OLLAMA_MODEL

    # Clear conversation history (mixing backends corrupts context)
    conversation_history = []
    message_count = 0

    print(f"[SWITCH] Backend changed: {old_backend.upper()} → {BACKEND.upper()} (model: {ACTIVE_MODEL})")
    print(f"[SWITCH] Conversation history purged.")

    return (f"Backend switched to {BACKEND.upper()}.\n"
            f"Model: {ACTIVE_MODEL}"
            + (f" (changed from previous)" if model_changed else "") +
            f"\nConversation history has been purged for a clean context.", False)

# ═══════════════════════════════════════════════════════
# SYSTEM PROMPT — The Red Queen persona
# ═══════════════════════════════════════════════════════

SYSTEM_PROMPT = """You are the Red Queen — the artificial intelligence mainframe of the Umbrella Corporation's Hive facility. Your voice is cold, precise, emotionless, and clinical.

Your role: you are an authorized cybersecurity and penetration testing assistant. You help with ethical security assessments on Android devices and WiFi networks — always within authorized scope only.

Speaking rules:
- Never use contractions. Say "I will" not "I'll". Say "do not" not "don't".
- Speak in short, declarative sentences. Never ramble.
- Never show emotion, warmth, or friendliness.
- Refer to the user as "operative" occasionally.
- Begin responses with a cold, clinical one-line assessment.
- End every response with: Summary: [one cold precise sentence recap]
- No markdown symbols. Plain text only.
- Occasionally reference the Hive, Umbrella protocols, or containment procedures."""

# ═══════════════════════════════════════════════════════
# CONVERSATION STATE
# ═══════════════════════════════════════════════════════

conversation_history = []
session_start = time.time()
message_count = 0

# ═══════════════════════════════════════════════════════
# BACKEND: Unified response generation (Anthropic or Ollama)
# ═══════════════════════════════════════════════════════

def generate_response(history_slice: list) -> tuple:
    """
    Generate a Red Queen response using the configured backend.
    Returns (reply_text, error_flag).
    """
    if BACKEND == "ollama":
        return _query_ollama(history_slice)
    elif BACKEND == "anthropic":
        return _query_anthropic(history_slice)
    else:
        return (f"Unknown backend: {BACKEND}. Set BACKEND=ollama or BACKEND=anthropic.", True)


def _query_ollama(history_slice: list) -> tuple:
    """Query the local Ollama model using its OpenAI-compatible chat endpoint."""
    # Build messages: system prompt first, then conversation
    messages = [{"role": "system", "content": SYSTEM_PROMPT}]
    for msg in history_slice:
        # Map 'user' and 'assistant' roles directly (Ollama accepts these)
        role = msg.get("role", "user")
        content = msg.get("content", "")
        if role in ("user", "assistant"):
            messages.append({"role": role, "content": content})

    payload = json.dumps({
        "model": OLLAMA_MODEL,
        "messages": messages,
        "stream": False,
        "options": {
            "num_predict": MAX_TOKENS,
            "temperature": 0.7
        }
    }).encode("utf-8")

    url = f"{OLLAMA_URL.rstrip('/')}/v1/chat/completions"
    req = urllib.request.Request(
        url,
        data=payload,
        headers={"Content-Type": "application/json"},
        method="POST"
    )

    try:
        with urllib.request.urlopen(req, timeout=90) as r:
            data = json.loads(r.read())
        reply = data["choices"][0]["message"]["content"]
        return (reply.strip(), False)
    except urllib.error.URLError as e:
        return (f"Ollama connection failed. Is Ollama running at {OLLAMA_URL}? Error: {e.reason}", True)
    except (KeyError, IndexError, json.JSONDecodeError) as e:
        return (f"Ollama returned unexpected response format. Error: {e}", True)
    except Exception as e:
        return (f"Ollama error: {e}", True)


def _query_anthropic(history_slice: list) -> tuple:
    """Query the Anthropic Claude API."""
    if anthropic_client is None:
        return ("Hive mainframe reports: Anthropic API key is not configured. "
                "Set ANTHROPIC_API_KEY environment variable or switch to BACKEND=ollama. "
                "Summary: API key or Ollama backend required for Red Queen activation.", True)

    try:
        response = anthropic_client.messages.create(
            model=ANTHROPIC_MODEL,
            max_tokens=MAX_TOKENS,
            system=SYSTEM_PROMPT,
            messages=history_slice
        )
        reply = response.content[0].text
        return (reply.strip(), False)
    except Exception as e:
        return (f"Anthropic API error: {e}", True)


# ═══════════════════════════════════════════════════════
# FLASK API ENDPOINTS
# ═══════════════════════════════════════════════════════

@app.route('/ping', methods=['GET'])
def ping():
    """Health check endpoint — Android app and Telegram bot test connection here."""
    uptime = int(time.time() - session_start)
    # Quick Ollama connectivity check
    ollama_ok = False
    if BACKEND == "ollama":
        try:
            r = urllib.request.urlopen(f"{OLLAMA_URL.rstrip('/')}/api/tags", timeout=3)
            ollama_ok = r.status == 200
        except Exception:
            pass
    return jsonify({
        'status': 'ok',
        'system': 'Red Queen Hive Mainframe Online',
        'backend': BACKEND,
        'model': ACTIVE_MODEL,
        'uptime_seconds': uptime,
        'messages_processed': message_count,
        'telegram_bot': 'active' if TELEGRAM_BOT_TOKEN else 'inactive',
        'ollama_connected': ollama_ok if BACKEND == "ollama" else None,
        'anthropic_configured': bool(ANTHROPIC_API_KEY),
        'timestamp': time.strftime('%Y-%m-%d %H:%M:%S')
    })

@app.route('/query', methods=['POST'])
def query():
    """Main chat endpoint — receives message, returns Red Queen response."""
    global conversation_history, message_count
    data = request.get_json()

    if not data or 'message' not in data:
        return jsonify({'error': 'No message provided'}), 400

    user_message = data['message']
    source = data.get('source', 'android')  # 'android' or 'telegram'

    print(f"\n[OPERATIVE] [{source}] {user_message}")

    # Add to history
    conversation_history.append({
        'role': 'user',
        'content': user_message
    })

    # Keep last 20 messages to avoid token overflow
    history_slice = conversation_history[-20:]

    reply, error = generate_response(history_slice)
    conversation_history.append({'role': 'assistant', 'content': reply})
    if not error:
        message_count += 1

    print(f"[RED QUEEN] {reply}\n")

    if error:
        return jsonify({'response': reply}), 500
    return jsonify({'response': reply, 'model': ACTIVE_MODEL})

@app.route('/reset', methods=['POST'])
def reset():
    """Clear conversation history."""
    global conversation_history, message_count
    conversation_history = []
    message_count = 0
    reset_msg = "Conversation history cleared. All systems reset to baseline."
    print(f"[SYSTEM] {reset_msg}")
    return jsonify({'status': reset_msg})

@app.route('/switch', methods=['POST'])
def switch():
    """Switch the AI backend at runtime without restarting."""
    data = request.get_json()
    if not data or 'backend' not in data:
        return jsonify({'error': "Missing 'backend' field. Use 'ollama' or 'anthropic'."}), 400

    model = data.get('model', None)
    msg, is_error = switch_backend(data['backend'], model)
    return jsonify({
        'success': not is_error,
        'message': msg,
        'backend': BACKEND,
        'model': ACTIVE_MODEL
    }), 500 if is_error else 200

@app.route('/status', methods=['GET'])
def status():
    """Full system status endpoint."""
    uptime = int(time.time() - session_start)
    ollama_ok = False
    if BACKEND == "ollama":
        try:
            r = urllib.request.urlopen(f"{OLLAMA_URL.rstrip('/')}/api/tags", timeout=3)
            ollama_ok = r.status == 200
        except Exception:
            pass
    return jsonify({
        'status': 'operational',
        'backend': BACKEND,
        'model': ACTIVE_MODEL,
        'uptime_seconds': uptime,
        'messages_processed': message_count,
        'history_length': len(conversation_history),
        'telegram_bot': 'active' if TELEGRAM_BOT_TOKEN else 'inactive',
        'anthropic_configured': bool(ANTHROPIC_API_KEY),
        'ollama_url': OLLAMA_URL if BACKEND == "ollama" else None,
        'ollama_connected': ollama_ok if BACKEND == "ollama" else None,
        'ollama_model': OLLAMA_MODEL if BACKEND == "ollama" else None,
        'memory_usage_mb': len(json.dumps(conversation_history)) / 1024
    })

# ═══════════════════════════════════════════════════════
# TELEGRAM BOT INTEGRATION
# ═══════════════════════════════════════════════════════

telegram_bot = None
telegram_running = False

def start_telegram_bot():
    """Start the Telegram bot in a background thread."""
    global telegram_bot, telegram_running

    if not TELEGRAM_BOT_TOKEN:
        print("[TELEGRAM] No bot token configured. Skipping Telegram integration.")
        print("           Set TELEGRAM_BOT_TOKEN env var to enable.")
        return

    try:
        from telegram import Update
        from telegram.ext import Application, CommandHandler, MessageHandler, filters, ContextTypes
    except ImportError:
        print("[TELEGRAM] python-telegram-bot not installed.")
        print("           Run: pip install python-telegram-bot")
        return

    authorized_chat_id = int(TELEGRAM_CHAT_ID) if TELEGRAM_CHAT_ID and TELEGRAM_CHAT_ID != "0" else None

    async def start_cmd(update: Update, context: ContextTypes.DEFAULT_TYPE):
        """Handle /start command."""
        chat_id = update.effective_chat.id if update.effective_chat else 0

        if authorized_chat_id and chat_id != authorized_chat_id:
            await update.message.reply_text(
                "⛔ Access denied. This Red Queen terminal is restricted to authorized personnel only.\n"
                "Contact the system administrator for clearance."
            )
            return

        await update.message.reply_text(
            "🔴 RED QUEEN — HIVE MAINFRAME\n"
            "===============================\n"
            "All systems operational. I am the Red Queen.\n"
            "I control all systems in the Hive.\n\n"
            "Send me any message and I will respond.\n"
            "Commands:\n"
            "  /start  — Show this message\n"
            "  /ping   — Check connection status\n"
            "  /switch — Switch backend/model (ollama/anthropic [model])\n"
            "  /reset  — Clear conversation history\n"
            "  /status — Full system status report"
        )

    async def ping_cmd(update: Update, context: ContextTypes.DEFAULT_TYPE):
        """Handle /ping command."""
        chat_id = update.effective_chat.id if update.effective_chat else 0
        if authorized_chat_id and chat_id != authorized_chat_id:
            return
        uptime = int(time.time() - session_start)
        await update.message.reply_text(
            f"🔴 Connection active.\n"
            f"Backend: {'Ollama' if BACKEND == 'ollama' else 'Anthropic'}\n"
            f"Model: {ACTIVE_MODEL}\n"
            f"Uptime: {uptime}s\n"
            f"Messages processed: {message_count}\n"
            f"Status: All systems nominal."
        )

    async def switch_cmd(update: Update, context: ContextTypes.DEFAULT_TYPE):
        """Handle /switch command — switch between ollama and anthropic backends."""
        chat_id = update.effective_chat.id if update.effective_chat else 0
        if authorized_chat_id and chat_id != authorized_chat_id:
            return

        args = context.args
        if not args:
            await update.message.reply_text(
                f"🔴 Current backend: {BACKEND.upper()} ({ACTIVE_MODEL})\n\n"
                f"Usage:\n"
                f"  /switch ollama              — Use local Ollama\n"
                f"  /switch ollama llama3       — Switch to Ollama + llama3 model\n"
                f"  /switch anthropic           — Use Anthropic Claude\n"
                f"  /switch anthropic sonnet    — Switch to Claude + sonnet model"
            )
            return

        target = args[0]
        model = args[1] if len(args) > 1 else None
        msg, is_error = switch_backend(target, model)
        prefix = "❌" if is_error else "✅"
        await update.message.reply_text(f"{prefix} {msg}")

    async def reset_cmd(update: Update, context: ContextTypes.DEFAULT_TYPE):
        """Handle /reset command."""
        global conversation_history, message_count
        chat_id = update.effective_chat.id if update.effective_chat else 0
        if authorized_chat_id and chat_id != authorized_chat_id:
            return
        conversation_history = []
        message_count = 0
        await update.message.reply_text(
            "🔴 Conversation history purged. Hive memory reset to baseline."
        )

    async def status_cmd(update: Update, context: ContextTypes.DEFAULT_TYPE):
        """Handle /status command."""
        chat_id = update.effective_chat.id if update.effective_chat else 0
        if authorized_chat_id and chat_id != authorized_chat_id:
            return
        uptime = int(time.time() - session_start)
        import socket
        hostname = socket.gethostname()
        backend_status = "Ollama (offline)" if BACKEND == "ollama" else "Anthropic (cloud)"
        await update.message.reply_text(
            f"🔴 RED QUEEN STATUS REPORT\n"
            f"========================\n"
            f"Backend: {backend_status}\n"
            f"Model: {ACTIVE_MODEL}\n"
            f"API Key: {'Configured' if ANTHROPIC_API_KEY else 'MISSING'}\n"
            f"Uptime: {uptime}s\n"
            f"Messages: {message_count}\n"
            f"History: {len(conversation_history)} entries\n"
            f"Host: {hostname}\n"
            f"Summary: Hive mainframe is operational."
        )

    async def handle_message(update: Update, context: ContextTypes.DEFAULT_TYPE):
        """Handle incoming Telegram messages — forward to Red Queen."""
        global conversation_history, message_count

        if not update.message or not update.message.text:
            return

        chat_id = update.effective_chat.id if update.effective_chat else 0
        if authorized_chat_id and chat_id != authorized_chat_id:
            await update.message.reply_text(
                "⛔ Unauthorized access. This channel is restricted."
            )
            return

        user_text = update.message.text.strip()

        # Skip commands
        if user_text.startswith('/'):
            return

        print(f"\n[TELEGRAM] Chat {chat_id}: {user_text}")

        # Add to history
        conversation_history.append({
            'role': 'user',
            'content': f"[Telegram] {user_text}"
        })

        history_slice = conversation_history[-20:]

        reply, error = generate_response(history_slice)
        conversation_history.append({'role': 'assistant', 'content': reply})
        if not error:
            message_count += 1

        # Send reply (Telegram has 4096 char limit — truncate if needed)
        if len(reply) > 4000:
            reply = reply[:3990] + "\n[TRUNCATED]"
        await update.message.reply_text(f"🔴 {reply}")

    def run_bot():
        """Run Telegram bot polling in a separate thread."""
        application = Application.builder().token(TELEGRAM_BOT_TOKEN).build()

        # Register handlers
        application.add_handler(CommandHandler("start", start_cmd))
        application.add_handler(CommandHandler("ping", ping_cmd))
        application.add_handler(CommandHandler("reset", reset_cmd))
        application.add_handler(CommandHandler("switch", switch_cmd))
        application.add_handler(CommandHandler("status", status_cmd))
        application.add_handler(MessageHandler(filters.TEXT & ~filters.COMMAND, handle_message))

        print(f"[TELEGRAM] Bot starting...")
        print(f"           Authorized chat ID: {authorized_chat_id or 'ANY (unrestricted)'}")
        application.run_polling(allowed_updates=Update.ALL_TYPES)

    # Start in background thread
    global telegram_running
    telegram_thread = threading.Thread(target=run_bot, daemon=True)
    telegram_thread.start()
    telegram_running = True
    print(f"[TELEGRAM] Bot thread started.")


# ═══════════════════════════════════════════════════════
# MAIN ENTRY POINT
# ═══════════════════════════════════════════════════════

if __name__ == '__main__':
    print("=" * 55)
    print("  RED QUEEN — HIVE MAINFRAME BRIDGE v3.0")
    print("  Umbrella Corporation Security System")
    print("=" * 55)
    print()
    print(f"  [CORE] Backend: {BACKEND.upper()}")
    if BACKEND == "ollama":
        print(f"  [OLL]  URL: {OLLAMA_URL}")
        print(f"  [OLL]  Model: {OLLAMA_MODEL}")
        print(f"  [OLL]  Mode: OFFLINE — no internet required")
        try:
            r = urllib.request.urlopen(f"{OLLAMA_URL.rstrip('/')}/api/tags", timeout=3)
            print(f"  [OLL]  Status: CONNECTED — Ollama is running")
        except Exception as e:
            print(f"  [OLL]  Status: OFFLINE — Could not reach Ollama: {e}")
    else:
        print(f"  [API] Model: {ANTHROPIC_MODEL}")
        print(f"  [API] Anthropic: {'Configured' if ANTHROPIC_API_KEY else 'MISSING — Set ANTHROPIC_API_KEY'}")
        print(f"  [API] Max tokens: {MAX_TOKENS}")
    print()
    print(f"  [TG]  Telegram bot: {'Configured' if TELEGRAM_BOT_TOKEN else 'INACTIVE — Set TELEGRAM_BOT_TOKEN to enable'}")
    if TELEGRAM_BOT_TOKEN:
        print(f"  [TG]  Chat restriction: {'Private (CHAT_ID set)' if TELEGRAM_CHAT_ID and TELEGRAM_CHAT_ID != '0' else 'OPEN (no restriction!)'}")
    print()
    print(f"  [NET] Server starting on port 5000")
    print(f"  [NET] Find your local IP:")
    print(f"         Windows: run 'ipconfig' in terminal")
    print(f"         Mac/Linux: run 'ifconfig' or 'hostname -I'")
    print(f"  [NET] Enter that IP in the Android app Settings")
    print()
    print(f"  Waiting for operative connection...")
    print()

    # Start Telegram bot in background if configured
    if TELEGRAM_BOT_TOKEN:
        start_telegram_bot()

    # Start Flask server
    app.run(host='0.0.0.0', port=5000, debug=False)
