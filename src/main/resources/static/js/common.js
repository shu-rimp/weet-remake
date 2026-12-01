// 모든 화면이 함께 쓰는 API 호출, 헤더, 포맷 함수

export const $ = (selector, root = document) => root.querySelector(selector);

/** 서버에서 온 문자열을 HTML에 넣을 때는 항상 이스케이프한다 */
export function esc(value) {
  return String(value ?? "").replace(/[&<>"']/g, (c) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
  })[c]);
}

// ------------------------------------------------------------------ API

export class ApiError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

/** 응답 상태 코드까지 필요할 때 (200 PAID / 202 CONFIRMING 구분 등) */
export async function request(path, { method = "GET", body } = {}) {
  let res;
  try {
    res = await fetch(path, {
      method,
      headers: body !== undefined ? { "Content-Type": "application/json" } : {},
      body: body !== undefined ? JSON.stringify(body) : undefined,
      credentials: "same-origin",
    });
  } catch {
    throw new ApiError(0, "NETWORK", "네트워크 연결을 확인해 주세요.");
  }
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { /* 본문이 JSON이 아님 */ }
  if (!res.ok) throw new ApiError(res.status, data?.code ?? "UNKNOWN", data?.message ?? res.statusText);
  return { status: res.status, data };
}

export const api = async (path, options) => (await request(path, options)).data;

const MESSAGES = {
  LOGIN_FAILED: "이메일 또는 비밀번호가 맞지 않아요.",
  DUPLICATE_EMAIL: "이미 가입된 이메일이에요.",
  VALIDATION_FAILED: "입력한 내용을 다시 확인해 주세요.",
  ALREADY_ENROLLED: "이미 수강 중인 클래스예요.",
  ORDER_IN_PROGRESS: "다른 창에서 결제를 진행 중인 주문이 있어요. 그 창에서 결제를 마치거나 닫아 주세요. 결제하지 않은 주문은 15분 뒤 자동으로 취소돼요.",
  ALREADY_ISSUED: "이미 받은 쿠폰이에요.",
  AMOUNT_MISMATCH: "결제 금액이 주문 금액과 달라요.",
  NOT_FOUND: "요청한 정보를 찾을 수 없어요.",
  INVALID_STATE: "지금은 처리할 수 없는 상태예요.",
  CONFLICT: "이미 처리된 요청이에요.",
  INTERNAL_ERROR: "일시적인 오류가 발생했어요. 잠시 후 다시 시도해 주세요.",
};

/** 화면에 보여줄 메시지. 토스 거절 코드는 서버가 넘겨준 토스의 한국어 메시지를 그대로 쓴다 */
export function errorMessage(error, overrides = {}) {
  if (!(error instanceof ApiError)) return "알 수 없는 오류가 발생했어요.";
  if (error.status === 401 && error.code !== "LOGIN_FAILED") return "로그인이 필요해요.";
  return overrides[error.code] ?? MESSAGES[error.code] ?? error.message;
}

// ------------------------------------------------------------------ 로그인 상태와 헤더

export async function currentUser() {
  try {
    return await api("/api/auth/me");
  } catch (e) {
    if (e.status === 401) return null;
    throw e;
  }
}

/** 체험하기: 방문자마다 새 체험 계정을 만들어 로그인한다 (계정을 같이 쓰면 쿠폰과 수강 제약에 서로 막힘) */
export async function loginAsDemo() {
  await api("/api/auth/demo", { method: "POST" });
}

export function loginUrl(next = location.pathname + location.search + location.hash) {
  return `/login.html?next=${encodeURIComponent(next)}`;
}

/** 로그인이 필요한 화면: 비로그인이면 로그인 화면으로 보낸다 */
export async function requireUser() {
  const me = await currentUser();
  if (!me) location.replace(loginUrl());
  return me;
}

/** active: "classes" | "orders" | "coupons" */
export async function mountHeader(active, me) {
  if (me === undefined) me = await currentUser().catch(() => null);
  const header = document.createElement("header");
  header.className = "site-header";
  header.innerHTML = `
    <div class="container">
      <a class="logo" href="/"><span class="logo-mark"></span>weet</a>
      <nav class="nav">
        <a href="/" class="${active === "classes" ? "active" : ""}">클래스</a>
        ${me ? `
          <a href="/me.html#orders" class="${active === "orders" ? "active" : ""}">결제 내역</a>
          <a href="/me.html#coupons" class="${active === "coupons" ? "active" : ""}">쿠폰함</a>` : ""}
      </nav>
      <div class="header-right">
        ${me
          ? `<span class="hello"><b>${esc(me.name)}</b>님</span><button class="btn-text" id="logout">로그아웃</button>`
          : `<a class="btn btn-sm" href="${esc(loginUrl())}">로그인</a>`}
      </div>
    </div>`;
  const banner = document.createElement("div");
  banner.className = "test-banner";
  banner.innerHTML = `<b>테스트 환경</b> · 토스페이먼츠 테스트 결제라 실제로 돈이 나가지 않아요`;
  document.body.prepend(header);
  document.body.prepend(banner);

  header.querySelector("#logout")?.addEventListener("click", async () => {
    await request("/api/auth/logout", { method: "POST" }).catch(() => {});
    location.href = "/";
  });
  return me;
}

// ------------------------------------------------------------------ 토스트

export function toast(message, kind = "") {
  let root = $(".toast-root");
  if (!root) {
    root = document.createElement("div");
    root.className = "toast-root";
    root.setAttribute("role", "status");
    document.body.append(root);
  }
  const el = document.createElement("div");
  el.className = `toast ${kind}`;
  el.textContent = message;
  root.append(el);
  setTimeout(() => el.remove(), 3200);
}

// ------------------------------------------------------------------ 포맷

export const won = (n) => `${Number(n).toLocaleString("ko-KR")}원`;
export const amountHtml = (n) => `${Number(n).toLocaleString("ko-KR")}<small>원</small>`;

/** LocalDate "2027-01-04" → "2027.01.04" */
export const date = (s) => (s ? s.replaceAll("-", ".") : "");
export const shortDate = (s) => (s ? s.slice(5).replace("-", ".") : "");

/** Instant → "2026.12.01 14:30" (KST) */
export function dateTime(s) {
  if (!s) return "";
  const parts = new Intl.DateTimeFormat("ko-KR", {
    timeZone: "Asia/Seoul", year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", hour12: false,
  }).formatToParts(new Date(s));
  const get = (t) => parts.find((p) => p.type === t)?.value;
  return `${get("year")}.${get("month")}.${get("day")} ${get("hour")}:${get("minute")}`;
}

export function weeks(start, end) {
  const days = (new Date(end) - new Date(start)) / 86400000 + 1;
  return Math.max(1, Math.round(days / 7));
}

export const TYPE_LABEL = { COUNT: "횟수제", PERIOD: "기간제" };

/** 카드 커버에 크게 쓸 값: 횟수제는 "10회", 기간제는 "4주" */
/** V3 시드의 결제 체험 클래스: 토스 카드 최소 결제 금액(100원)으로 만든 클래스 */
export const isTrial = (c) => c.amount === 100;

export function coverValue(c) {
  return c.type === "COUNT"
    ? `${c.count}<small>회</small>`
    : `${weeks(c.startDate, c.endDate)}<small>주</small>`;
}

export function schedule(c) {
  return c.type === "COUNT" ? `총 ${c.count}회` : `${date(c.startDate)} – ${shortDate(c.endDate)}`;
}

/** 모집 상태 배지: 모집 마감 / 정원 마감 / 마감 임박 / 모집 중 */
export function classStatus(c) {
  if (c.state === "CLOSED") return { text: "모집 마감", cls: "", open: false };
  const left = c.capacity - c.reservedCount;
  if (left <= 0) return { text: "정원 마감", cls: "red", open: false };
  if (left <= 2) return { text: `${left}자리 남음`, cls: "amber", open: true };
  return { text: "모집 중", cls: "green", open: true };
}

export function couponValue(b) {
  return b.discountPercent != null ? `${b.discountPercent}%` : won(b.discountAmount);
}

export function couponConditions(b) {
  const parts = [];
  if (b.minimumOrderAmount) parts.push(`${won(b.minimumOrderAmount)} 이상 결제 시`);
  if (b.maximumDiscountAmount) parts.push(`최대 ${won(b.maximumDiscountAmount)} 할인`);
  parts.push(b.startDate || b.endDate ? `${date(b.startDate) || "지금부터"} ~ ${date(b.endDate) || "기한 없음"}` : "기한 없음");
  return parts.join(" · ");
}

export function setLoading(button, loading, label) {
  if (loading) {
    button.dataset.label = button.innerHTML;
    button.disabled = true;
    button.innerHTML = `<span class="spinner"></span>${label ?? ""}`;
  } else {
    button.disabled = false;
    button.innerHTML = button.dataset.label ?? button.innerHTML;
  }
}
