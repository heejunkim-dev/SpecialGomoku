"use strict";

const $ = (id) => document.getElementById(id);
const SESSION_KEY = "omok-seat";
const SILENCE_LIMIT_MS = 25_000;

const MODE_HELP = {
	AUTO: "돌 5개 이상이 이어지는 순간 바로 이깁니다.",
	DECLARE: "‘오목!’을 누르고 둔 수로 5개 이상이 되면 이기고, 아니면 집니다. 선언하지 않으면 5개가 되어도 알려주지 않습니다.",
};
const MODE_NAME = { AUTO: "자동 판정", DECLARE: "직접 선언" };

let socket = null;
let lastHeard = 0;
let reconnectTimer = null;
let finishedHere = false; // 다른 창이 자리를 이어받았거나 방이 사라져 다시 접속하지 않는다.
let queued = null; // 연결되면 보낼 방 만들기/들어가기 요청
let state = null;
let pending = false; // 서버의 답을 기다리는 중
let declaring = false;
let picked = null;
let hovered = null;
let graceEndsAt = null;
let messageTimer = null;
let invitedRoom = new URLSearchParams(location.search).get("room");

/* ---------- 자리 기억하기: 창마다 따로 저장되는 sessionStorage를 쓴다 ---------- */

function savedSeat() {
	try {
		const seat = JSON.parse(sessionStorage.getItem(SESSION_KEY));
		return seat && seat.room === invitedRoom ? seat : null;
	} catch {
		return null;
	}
}

/* ---------- 통신 ---------- */

function connect() {
	clearTimeout(reconnectTimer);
	if (socket) {
		socket.onopen = socket.onmessage = socket.onclose = null;
		socket.close();
	}
	const ws = new WebSocket(`${location.protocol === "https:" ? "wss" : "ws"}://${location.host}/ws`);
	socket = ws;
	lastHeard = Date.now();
	ws.onopen = () => {
		lastHeard = Date.now();
		const seat = savedSeat();
		if (seat) {
			send({ type: "resume", room: seat.room, token: seat.token });
		} else {
			$("connection").hidden = true;
			if (queued) send(queued);
		}
		queued = null;
	};
	ws.onmessage = (event) => {
		lastHeard = Date.now();
		receive(JSON.parse(event.data));
	};
	ws.onclose = () => {
		if (finishedHere) return;
		$("connection").hidden = false;
		pending = true;
		reconnectTimer = setTimeout(connect, 1000);
	};
}

function send(message) {
	if (socket && socket.readyState === WebSocket.OPEN) {
		socket.send(JSON.stringify(message));
		return true;
	}
	return false;
}

function reviveIfSilent() {
	if (socket && !finishedHere && Date.now() - lastHeard > SILENCE_LIMIT_MS) {
		$("connection").hidden = false;
		pending = true;
		connect();
	}
}

function receive(message) {
	switch (message.type) {
		case "ping":
			send({ type: "pong" });
			break;
		case "joined":
			invitedRoom = message.room;
			sessionStorage.setItem(SESSION_KEY, JSON.stringify({ room: message.room, token: message.token }));
			history.replaceState(null, "", `/?room=${message.room}`);
			break;
		case "state":
			applyState(message);
			break;
		case "error":
			showError(message);
			break;
		case "replaced":
			stopHere("다른 창에서 이어서 하고 있습니다", "이 창은 닫아도 됩니다.");
			break;
	}
}

function showError({ code, message }) {
	pending = false;
	$("connection").hidden = true;
	const resuming = savedSeat() && !state;
	if (code === "SEAT_NOT_FOUND" || (code === "ROOM_NOT_FOUND" && (state || resuming))) {
		sessionStorage.removeItem(SESSION_KEY);
		stopHere("방이 사라졌습니다", "오래 비어 있었거나 서버가 다시 시작된 방입니다.");
	} else if (state) {
		flash(message);
		renderGame();
	} else {
		$("home-error").textContent = message;
	}
}

function stopHere(title, message) {
	finishedHere = true;
	clearTimeout(reconnectTimer);
	socket.close();
	if ($("resign-dialog").open) $("resign-dialog").close();
	$("lost-title").textContent = title;
	$("lost-message").textContent = message;
	show("lost");
}

function show(name) {
	for (const id of ["home", "waiting", "game", "lost"]) $(id).hidden = id !== name;
}

/* ---------- 처음 화면 ---------- */

function showHome() {
	if (invitedRoom) {
		$("invited").textContent = `${invitedRoom}번 방에 초대받았습니다. 닉네임을 입력하고 들어가세요.`;
		$("invited").hidden = false;
		$("create-form").hidden = true;
		$("room-field").hidden = true;
	}
	updateModeHelp();
	show("home");
	$("nickname").focus();
}

function updateModeHelp() {
	$("mode-help").textContent = MODE_HELP[document.querySelector("[name=mode]:checked").value];
}

function request(message) {
	$("home-error").textContent = "";
	const nickname = $("nickname").value.trim();
	if (!nickname) {
		$("home-error").textContent = "닉네임을 입력해 주세요.";
		$("nickname").focus();
		return;
	}
	if (message.type === "join" && !/^\d{4}$/.test(message.room)) {
		$("home-error").textContent = "방 번호 4자리를 입력해 주세요.";
		if (!invitedRoom) $("room-number").focus();
		return;
	}
	message.nickname = nickname;
	if (!send(message)) queued = message;
}

$("create-form").addEventListener("change", updateModeHelp);
$("create-form").addEventListener("submit", (event) => {
	event.preventDefault();
	const form = new FormData(event.target);
	request({ type: "create", size: Number(form.get("size")), mode: form.get("mode") });
});
$("join-form").addEventListener("submit", (event) => {
	event.preventDefault();
	request({ type: "join", room: invitedRoom ?? $("room-number").value.trim() });
});
$("nickname").addEventListener("keydown", (event) => {
	if (event.key === "Enter" && !event.isComposing && invitedRoom) $("join-form").requestSubmit();
});

/* ---------- 상태 반영 ---------- */

function applyState(next) {
	state = next;
	pending = false;
	$("connection").hidden = true;
	clearFlash();

	const taken = picked && next.stones.some((s) => s.x === picked.x && s.y === picked.y);
	if (!next.myTurn || taken) picked = null;
	if (!next.myTurn) {
		declaring = false;
		hovered = null;
	}
	if (next.phase !== "PLAYING" && $("resign-dialog").open) $("resign-dialog").close();

	const grace = next.opponent?.graceSeconds;
	graceEndsAt = grace == null ? null : Date.now() + grace * 1000;

	if (next.phase === "WAITING") {
		renderWaiting();
	} else {
		show("game");
		renderGame();
	}
}

function renderWaiting() {
	const { opponent, room } = state;
	$("waiting-title").textContent = opponent
		? `${opponent.nickname}님이 돌아오면 시작합니다`
		: "친구를 기다리는 중";
	$("waiting-room").textContent = room;
	$("invite-field").hidden = Boolean(opponent);
	if (!opponent) fillInviteLink(room);
	show("waiting");
}

async function fillInviteLink(room) {
	const input = $("invite-link");
	let origin = location.origin;
	if (["localhost", "127.0.0.1", "[::1]"].includes(location.hostname)) {
		try {
			const { address } = await (await fetch("/api/lan-address")).json();
			if (address) origin = `http://${address}${location.port ? `:${location.port}` : ""}`;
		} catch {
			// 주소를 알 수 없으면 지금 주소를 그대로 쓴다.
		}
	}
	input.value = `${origin}/?room=${room}`;
}
$("invite-link").addEventListener("click", (event) => event.target.select());

function resultText({ outcome, reason }) {
	const name = state.opponent.nickname;
	const won = outcome === "WIN";
	return {
		FIVE: won ? "5개 이상을 이었습니다." : `${name}님이 5개 이상을 이었습니다.`,
		DECLARED: won ? "선언에 성공했습니다." : `${name}님이 선언에 성공했습니다.`,
		WRONG_DECLARATION: won ? `${name}님의 선언이 틀렸습니다.` : "선언했지만 5개가 아니었습니다.",
		RESIGN: won ? `${name}님이 기권했습니다.` : "기권했습니다.",
		DISCONNECT: won ? `${name}님이 60초 안에 돌아오지 않았습니다.` : "60초 안에 돌아오지 못했습니다.",
		DRAW: "판이 가득 찼습니다.",
	}[reason];
}

function renderGame() {
	const { phase, myTurn, opponent, me, result, mode, size, room } = state;
	const playing = phase === "PLAYING";

	$("turn").textContent = playing
		? (myTurn ? "내 차례" : `${opponent.nickname} 차례`)
		: { WIN: "이겼습니다", LOSE: "졌습니다", DRAW: "무승부" }[result.outcome];

	$("play-actions").hidden = !playing;
	$("end-actions").hidden = playing;
	$("declare").hidden = mode !== "DECLARE";
	$("declare").disabled = !myTurn;
	$("declare").setAttribute("aria-pressed", String(declaring));
	$("legend-opponent").textContent = opponent.nickname;
	$("rematch").disabled = me.rematch;
	$("rematch").textContent = me.rematch ? "상대를 기다리는 중" : "한 판 더";
	$("room-info").textContent = `${room}번 방 · ${size}줄 · ${MODE_NAME[mode]}`;

	renderNotice();
	renderBoard();
}

function renderNotice() {
	if (!state || state.phase === "WAITING") return;
	const { phase, opponent, result } = state;
	let text = "";
	let warn = false;
	if (messageTimer) {
		return;
	} else if (phase === "FINISHED") {
		text = resultText(result);
		if (!opponent.connected && result.reason !== "DISCONNECT") text += " 상대가 나갔습니다.";
		else if (opponent.rematch) text += ` ${opponent.nickname}님이 한 판 더 하자고 합니다.`;
	} else if (graceEndsAt != null) {
		const left = Math.max(0, Math.ceil((graceEndsAt - Date.now()) / 1000));
		text = `${opponent.nickname}님의 연결이 끊겼습니다. ${left}초 더 기다립니다.`;
		warn = true;
	} else if (declaring) {
		text = "이번 수로 5개가 안 되면 집니다.";
		warn = true;
	} else if (picked) {
		text = "같은 자리를 한 번 더 누르면 놓입니다.";
	}
	setNotice(text, warn);
}

function setNotice(text, warn) {
	if ($("notice").textContent !== text) $("notice").textContent = text;
	$("notice").classList.toggle("warn", warn);
}

/** 거절된 이유를 잠깐 보여준다. */
function flash(text) {
	clearFlash();
	setNotice(text, true);
	messageTimer = setTimeout(() => {
		messageTimer = null;
		renderNotice();
	}, 2500);
}

function clearFlash() {
	clearTimeout(messageTimer);
	messageTimer = null;
}

/* ---------- 판 그리기 ---------- */

function svg(name, attributes, text) {
	const node = document.createElementNS("http://www.w3.org/2000/svg", name);
	for (const [key, value] of Object.entries(attributes)) node.setAttribute(key, value);
	if (text != null) node.textContent = text;
	return node;
}

function renderBoard() {
	const { size, stones, last, result, myTurn } = state;
	const board = $("board");
	board.setAttribute("viewBox", `-0.75 -0.75 ${size + 0.5} ${size + 0.5}`);
	board.classList.toggle("active", myTurn);

	const defs = svg("defs", {});
	const gradient = svg("radialGradient", { id: "gray-stone", cx: "35%", cy: "30%", r: "75%" });
	gradient.append(
		svg("stop", { offset: "0", "stop-color": "#b4b9ba" }),
		svg("stop", { offset: "1", "stop-color": "#72787a" }));
	defs.append(gradient);

	let path = "";
	for (let i = 0; i < size; i++) path += `M0 ${i}H${size - 1}M${i} 0V${size - 1}`;
	const nodes = [defs, svg("path", { d: path, class: "grid", "stroke-linecap": "square" })];

	const middle = (size - 1) / 2;
	for (const [x, y] of [[middle, middle], [3, 3], [size - 4, 3], [3, size - 4], [size - 4, size - 4]]) {
		nodes.push(svg("circle", { cx: x, cy: y, r: 0.1, class: "star" }));
	}

	if (result) {
		const winning = new Set(result.winningStones.map((p) => `${p.x},${p.y}`));
		result.moves.forEach(({ x, y, mine }, index) => {
			const win = winning.has(`${x},${y}`) ? " win" : "";
			nodes.push(
				svg("circle", { cx: x, cy: y, r: 0.44, class: `stone ${mine ? "mine" : "theirs"}${win}` }),
				svg("text", { x, y, class: "number" }, index + 1));
		});
	} else {
		for (const { x, y } of stones) nodes.push(svg("circle", { cx: x, cy: y, r: 0.45, class: "stone" }));
		if (last) nodes.push(svg("circle", { cx: last.x, cy: last.y, r: 0.11, class: "last-dot" }));
		if (hovered && !picked) nodes.push(svg("circle", { cx: hovered.x, cy: hovered.y, r: 0.42, class: "hover" }));
		if (picked) nodes.push(svg("circle", { cx: picked.x, cy: picked.y, r: 0.42, class: "pick" }));
	}
	board.replaceChildren(...nodes);
}

/* ---------- 두기 ---------- */

/** 누른 위치에서 가장 가까운 빈 교차점. 둘 수 없으면 null */
function pointAt(event) {
	if (!state?.myTurn || pending) return null;
	const rect = $("board").getBoundingClientRect();
	const span = state.size + 0.5;
	const x = Math.round((event.clientX - rect.left) / rect.width * span - 0.75);
	const y = Math.round((event.clientY - rect.top) / rect.height * span - 0.75);
	const inside = x >= 0 && y >= 0 && x < state.size && y < state.size;
	return inside && !state.stones.some((s) => s.x === x && s.y === y) ? { x, y } : null;
}

const samePoint = (a, b) => a?.x === b?.x && a?.y === b?.y;

let pointerType = "mouse";
$("board").addEventListener("pointerdown", (event) => { pointerType = event.pointerType; });
$("board").addEventListener("click", (event) => {
	const point = pointAt(event);
	if (!point) return;
	if (pointerType !== "mouse" && !samePoint(picked, point)) {
		picked = point;
		renderGame();
		return;
	}
	pending = true;
	send({ type: "move", ...point, declare: declaring });
});
$("board").addEventListener("pointermove", (event) => {
	if (event.pointerType === "mouse") setHover(pointAt(event));
});
$("board").addEventListener("pointerleave", () => setHover(null));

function setHover(point) {
	if (samePoint(hovered, point)) return;
	hovered = point;
	if (state?.phase === "PLAYING") renderBoard();
}

$("declare").addEventListener("click", () => {
	declaring = !declaring;
	renderGame();
});
$("resign").addEventListener("click", () => {
	$("resign-dialog").returnValue = "";
	$("resign-dialog").showModal();
});
$("resign-dialog").addEventListener("close", () => {
	if ($("resign-dialog").returnValue === "resign") send({ type: "resign" });
});
$("rematch").addEventListener("click", () => send({ type: "rematch" }));

/* ---------- 시작 ---------- */

setInterval(() => {
	reviveIfSilent();
	if (graceEndsAt != null) renderNotice();
}, 1000);
document.addEventListener("visibilitychange", () => {
	if (!document.hidden) reviveIfSilent();
});

if (!savedSeat()) showHome();
connect();
