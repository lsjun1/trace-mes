import React, { useState, useEffect, useCallback } from "react";
import { createRoot } from "react-dom/client";
import {
  Activity,
  ArrowDownToLine,
  ArrowRight,
  ArrowUpRight,
  Boxes,
  Check,
  CheckCircle2,
  ChevronRight,
  ClipboardCheck,
  Database,
  Factory,
  FileText,
  FlaskConical,
  GitBranch,
  LayoutDashboard,
  LogOut,
  Package,
  Play,
  Plus,
  RefreshCw,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  TriangleAlert,
  Wifi,
  X,
} from "lucide-react";
import "./style.css";

type Row = Record<string, any>;
type Field = {
  name: string;
  label: string;
  type?: string;
  value?: any;
  options?: { value: string; label: string }[];
  min?: number;
  step?: string;
};
type Form = {
  title: string;
  description?: string;
  fields: Field[];
  submit: (v: Row) => Promise<any>;
  preview?: React.ReactNode;
  label?: string;
};
const REVIEW = (import.meta as any).env.VITE_REVIEW_MODE === "true";
const fmt = (n: any) => Number(n || 0).toLocaleString("ko-KR");
const time = (s: any) =>
  s
    ? new Date(s).toLocaleString("ko-KR", {
        month: "2-digit",
        day: "2-digit",
        hour: "2-digit",
        minute: "2-digit",
        hour12: false,
        timeZone: "Asia/Seoul",
      })
    : "—";
const label: Row = {
  PLANNED: "생산 준비",
  RUNNING: "생산 중",
  PAUSED: "일시정지",
  COMPLETED: "생산 완료",
  CANCELLED: "취소",
  PENDING: "검사·승인 대기",
  HOLD: "보류",
  RELEASED: "출하 승인",
  AVAILABLE: "사용 가능",
  REJECTED: "반려·불합격",
  REQUESTED: "검토 대기",
  APPROVED: "승인",
  OPEN: "미확인",
  ACKNOWLEDGED: "확인 중",
  RESOLVED: "해결",
  DISMISSED: "검토 종료",
  PASS: "합격",
  FAIL: "불합격",
  ONLINE: "연결",
  STALE: "수신 지연",
  UNKNOWN: "미수신",
  IN_PROGRESS: "조치 중",
  DATA_GAP: "데이터 공백",
  COUNTER_RESET: "카운터 초기화",
  COUNT_SPIKE: "수량 급증",
  OUT_OF_ORDER: "역순 수신",
  SESSION_CHANGED: "수집 세션 변경",
  UNATTRIBUTED: "미귀속 이벤트",
};
function Badge({ value }: { value: any }) {
  return <span className={"badge " + String(value).toLowerCase()}>{label[value] || value}</span>;
}
function Empty({ text = "아직 기록이 없습니다." }: { text?: string }) {
  return (
    <div className="empty">
      <Boxes size={30} />
      <p>{text}</p>
    </div>
  );
}
function Table({ heads, children }: { heads: string[]; children: React.ReactNode }) {
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            {heads.map((h) => (
              <th key={h}>{h}</th>
            ))}
          </tr>
        </thead>
        <tbody>{children}</tbody>
      </table>
    </div>
  );
}
const sources = [
  {
    tag: "제품 구조",
    title: "TE · 자동차용 하우징",
    url: "https://www.te.com/en/product-1801422-2.html",
    fact: "제품별 재질·핀 수·밀봉·잠금 구성이 다릅니다.",
    apply: "가상 품번과 제품 버전을 분리했습니다. 실제 TE 품번을 제조한다고 주장하지 않습니다.",
  },
  {
    tag: "검사 기준",
    title: "Yazaki · 하우징 검사",
    url: "https://connector.yazaki-group.com/common/ProductImage/manual/7114-3250YPES-15-017_MANUAL.pdf",
    fact: "버, 미성형, 균열, 변형, 이물 및 체결 상태를 확인합니다.",
    apply:
      "불량 유형의 참고 근거입니다. 실제 제품 공차나 표본 수를 임의로 산업 표준으로 사용하지 않습니다.",
  },
  {
    tag: "재료·공정",
    title: "BASF · PBT 가공",
    url: "https://plastics-rubber.basf.com/global/en/performance_polymers/industries/pp_automotive/products/ultradur",
    fact: "재질별 전처리와 성형 조건을 확인해야 합니다.",
    apply:
      "건조 배치와 원자재 Lot을 연결했습니다. 화면의 240분·100~120°C·수분 0.04%는 DEMO-R1 가정입니다.",
  },
  {
    tag: "설비 데이터",
    title: "EUROMAP 77 · IMM ↔ MES",
    url: "https://www.euromap.org/euromap77",
    fact: "사출기와 MES 사이의 데이터 교환 규격이 공개되어 있습니다.",
    apply: "데이터 의미를 참고한 JSON 수집기입니다. 실제 OPC UA 장비 호환 인증은 아닙니다.",
  },
  {
    tag: "수량의 의미",
    title: "OPC · 작업·사이클·수량",
    url: "https://reference.opcfoundation.org/specs/OPC-40083/18.4.7",
    fact: "설비 누적, 작업 사이클, 개수, 양품·불량·시험편을 구분합니다.",
    apply: "CYCLES/PARTS 단위와 세션을 명시합니다. 검사 판정과 총생산 수량을 분리했습니다.",
  },
  {
    tag: "추적 관리",
    title: "ARBURG · 공정·품질 연결",
    url: "https://www.arburg.com/en/gb/product-world/digital-products/scada-system-atcm/",
    fact: "식별자를 통해 공정 데이터와 품질 정보를 연결합니다.",
    apply:
      "이 MVP는 단일 원자재 Lot→작업지시→포장 단위 추적입니다. 개체별 추적은 지원하지 않습니다.",
  },
  {
    tag: "품질 판정",
    title: "Kistler · 공정 모니터링",
    url: "https://www.kistler.com/PL/en/sensors-for-monitoring-of-the-injection-molding-process/C00000060",
    fact: "충전 상태와 품질을 보기 위해 다양한 공정 측정값을 사용합니다.",
    apply: "온도 한 개만으로 제품을 합격 판정하지 않습니다. 수집 이상과 검사 결과를 분리합니다.",
  },
  {
    tag: "연구 데이터",
    title: "SKZ / Fraunhofer · ProBayes",
    url: "https://b2share.eudat.eu/records/k0v7s-jf859",
    fact: "PP·ABS 연구용 사출 부품의 사이클·검사 데이터입니다.",
    apply: "향후 재생 입력용 참고 자료입니다. 현재 시뮬레이터에 이 데이터를 사용한 것은 아닙니다.",
  },
];
const nav = [
  ["overview", "생산 현황", LayoutDashboard],
  ["orders", "작업지시", ClipboardCheck],
  ["findings", "데이터 검토", Activity],
  ["quality", "검사 · 포장", Package],
  ["materials", "자재 · 건조", Boxes],
  ["trace", "Lot 추적", GitBranch],
  ["simulator", "시뮬레이터", FlaskConical],
  ["sources", "설계 근거", FileText],
] as const;

const ticketActions: Record<string, string> = {
  ISSUE_CREATED: "접수",
  ISSUE_IN_PROGRESS: "조치 중",
  ISSUE_RESOLVED: "해결",
  ISSUE_REOPENED: "재조사",
};
function IssuePanel({
  issues,
  open,
  api,
}: {
  issues: Row[];
  open: (form: Form) => void;
  api: (path: string, body: Row) => Promise<any>;
}) {
  const [status, setStatus] = useState("");
  const [query, setQuery] = useState("");
  const term = query.trim().toLowerCase();
  const filtered = issues.filter(
    (i) =>
      (!status || status === i.state) &&
      [i.order_id, i.title, i.action_note, i.assignee, i.id].some((v) =>
        String(v ?? "")
          .toLowerCase()
          .includes(term),
      ),
  );
  const closed = issues.filter((i) => i.state === "RESOLVED").length;
  function edit(i: Row) {
    const reopen = i.state === "RESOLVED";
    open({
      title: reopen ? "재조사 시작" : "조치 기록",
      description: i.order_id + " / " + i.title,
      fields: reopen
        ? [{ name: "note", label: "재조사 사유", type: "textarea" }]
        : [
            {
              name: "state",
              label: "상태",
              options: [
                { value: "IN_PROGRESS", label: "조치 중" },
                { value: "RESOLVED", label: "해결" },
              ],
              value: "IN_PROGRESS",
            },
            { name: "note", label: "조치 내용", type: "textarea" },
          ],
      submit: (b) =>
        api("/issues/" + i.id, {
          ...b,
          state: reopen ? "REOPEN" : b.state,
          expectedRevision: i.revision,
        }),
    });
  }
  return (
    <section className="panel tickets" aria-label="현장 조사 티켓">
      <div className="panel-head">
        <div>
          <h2>현장 조사 티켓</h2>
          <p>
            최근 접수 100건 기준 · 미해결 {issues.length - closed}건 · 해결 {closed}건
          </p>
        </div>
        <span aria-live="polite">조회 {filtered.length}건</span>
      </div>
      <div className="toolbar">
        <label className="search">
          <Search size={16} />
          <input
            aria-label="티켓 검색"
            placeholder="작업지시, 조사 내용, 담당자 검색"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
          />
        </label>
        <select aria-label="티켓 상태" value={status} onChange={(e) => setStatus(e.target.value)}>
          <option value="">전체 상태</option>
          <option value="OPEN">미확인</option>
          <option value="IN_PROGRESS">조치 중</option>
          <option value="RESOLVED">해결</option>
        </select>
        <button
          onClick={() => {
            setQuery("");
            setStatus("");
          }}
        >
          초기화
        </button>
      </div>
      {filtered.length ? (
        <Table
          heads={[
            "작업지시",
            "조사 내용과 이력",
            "담당자",
            "상태",
            "접수 / 해결 시각 (한국 시간)",
            "조치",
          ]}
        >
          {filtered.map((i) => (
            <tr key={i.id}>
              <td>{i.order_id}</td>
              <td className="ticket-notes">
                <strong>{i.title}</strong>
                <small>{i.action_note}</small>
                {i.history?.length > 0 && (
                  <details>
                    <summary>이력 {i.history.length}건</summary>
                    {i.history.map((h: Row, k: number) => (
                      <div key={k}>
                        <strong>{ticketActions[h.action] || h.action}</strong> {h.actor} ·{" "}
                        {time(h.at)}
                        <small>{h.note}</small>
                      </div>
                    ))}
                  </details>
                )}
              </td>
              <td>{i.assignee}</td>
              <td>
                <Badge value={i.state} />
              </td>
              <td>
                접수 {time(i.created_at)}
                <small>
                  해결{" "}
                  {i.state === "RESOLVED"
                    ? i.resolved_at
                      ? time(i.resolved_at)
                      : "기록 없음"
                    : "—"}
                </small>
              </td>
              <td>
                {!REVIEW && (
                  <button onClick={() => edit(i)}>
                    {i.state === "RESOLVED" ? "재조사" : "조치 기록"}
                  </button>
                )}
              </td>
            </tr>
          ))}
        </Table>
      ) : (
        <Empty
          text={
            issues.length ? "조건에 맞는 티켓이 없습니다." : "아직 등록한 조사 티켓이 없습니다."
          }
        />
      )}
    </section>
  );
}
function App() {
  const [token, setToken] = useState(sessionStorage.getItem("trace-token") || "");
  const [data, setData] = useState<Row | null>(null);
  const [page, setPage] = useState("overview");
  const [selected, setSelected] = useState("");
  const [busy, setBusy] = useState(false);
  const [toast, setToast] = useState("");
  const [error, setError] = useState("");
  const [form, setForm] = useState<Form | null>(null);
  const [events, setEvents] = useState<Row[] | null>(null);
  const [trace, setTrace] = useState<Row | null>(null);
  const [query, setQuery] = useState("RESIN-001");
  const [login, setLogin] = useState({ username: "manager", password: "" });
  const [search, setSearch] = useState("");
  const api = useCallback(
    async (path: string, body?: Row) => {
      const r = await fetch("/api" + path, {
        method: body ? "POST" : "GET",
        headers: {
          "Content-Type": "application/json",
          ...(token ? { Authorization: "Bearer " + token } : {}),
        },
        body: body ? JSON.stringify(body) : undefined,
      });
      const b = await r.json();
      if (!r.ok) {
        if (r.status === 401 && path != "/auth/login") {
          setToken("");
          sessionStorage.removeItem("trace-token");
          setData(null);
        }
        throw new Error(b.message || "요청 처리에 실패했습니다.");
      }
      return b;
    },
    [token],
  );
  const refresh = useCallback(async () => {
    try {
      const s = REVIEW
        ? await fetch("/review-snapshot.json").then((r) => r.json())
        : await api("/state");
      setData(s);
      setError("");
    } catch (e: any) {
      setError(e.message);
    }
  }, [api]);
  useEffect(() => {
    if (token || REVIEW) {
      refresh();
      if (!REVIEW) {
        const t = setInterval(refresh, 5000);
        return () => clearInterval(t);
      }
    }
  }, [token, refresh]);
  useEffect(() => {
    if (toast) {
      const t = setTimeout(() => setToast(""), 6000);
      return () => clearTimeout(t);
    }
  }, [toast]);
  async function action(fn: () => Promise<any>, success = "기록을 저장했습니다.") {
    if (REVIEW) {
      setToast("검토용 사이트입니다. 데이터 변경은 로컬 Spring·PostgreSQL 앱에서 실행하세요.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const r = await fn();
      await refresh();
      setToast(success);
      return r;
    } catch (e: any) {
      setError(e.message);
      throw e;
    } finally {
      setBusy(false);
    }
  }
  const fire = (fn: () => Promise<any>, s?: string) => {
    action(fn, s).catch(() => {});
  };
  function open(f: Form) {
    if (REVIEW) {
      setToast("이 페이지는 읽기 전용 검토본입니다. 실제 업무 처리는 로컬 앱에서 가능합니다.");
      return;
    }
    setForm(f);
  }
  const orders: Row[] = data?.orders || [];
  const order: Row | undefined = orders.find((o) => o.id === selected) || orders[0];
  const admin = data?.user?.role === "ADMIN";
  const openCount = (data?.findings || []).filter((f: Row) =>
    ["OPEN", "ACKNOWLEDGED"].includes(f.state),
  ).length;
  const selectOrder = (id: string) => {
    setSelected(id);
    setPage("orders");
  };
  function newOrder() {
    open({
      title: "작업지시 등록",
      description: "가상 하우징 생산 조건을 선택하세요. 시작 전 자재 투입이 필요합니다.",
      fields: [
        {
          name: "machineId",
          label: "설비",
          options: data!.machines.map((m: Row) => ({ value: m.id, label: m.name })),
          value: "IM-01",
        },
        {
          name: "productId",
          label: "제품",
          options: data!.products.map((p: Row) => ({ value: p.id, label: p.name })),
          value: "HSG-DEMO-001",
        },
        {
          name: "moldId",
          label: "금형",
          options: data!.molds.map((m: Row) => ({ value: m.id, label: m.name })),
          value: "MOLD-04",
        },
        { name: "planQty", label: "계획 수량 (개)", type: "number", value: 1000, min: 1 },
        { name: "cavities", label: "활성 캐비티 수", type: "number", value: 4, min: 1 },
        { name: "cycleSec", label: "기준 사이클 (초)", type: "number", value: 30, min: 1 },
      ],
      submit: async (b) => {
        const r = await api("/orders", b);
        setSelected(r.id);
        setPage("orders");
        return r;
      },
    });
  }
  function charge(o: Row) {
    open({
      title: "생산 자재 투입",
      description:
        "MVP는 작업 시작 전 단일 Lot 투입을 지원합니다. 투입량은 kg, 생산량은 개로 분리합니다.",
      fields: [
        {
          name: "lotId",
          label: "자재 Lot",
          options: data!.materials.map((l: Row) => ({
            value: l.id,
            label: `${l.id} · ${label[l.status]}`,
          })),
          value: "RESIN-001",
        },
        {
          name: "dryingId",
          label: "건조 배치",
          options: data!.drying.map((d: Row) => ({
            value: d.id,
            label: `${d.id} · ${d.lot_id} · ${label[d.status]}`,
          })),
          value: "DRY-001",
        },
        {
          name: "qtyKg",
          label: "투입량 (kg)",
          type: "number",
          value: 1,
          min: 0.001,
          step: "0.001",
        },
      ],
      submit: (b) => api(`/orders/${o.id}/charges`, b),
    });
  }
  function correction(f: Row) {
    const candidate = f.details?.candidate || {};
    const entries = Object.entries(candidate).map(([bucket, delta]) => ({ bucket, delta }));
    if (!entries.length) {
      setToast("자동 재배치 후보가 없습니다. 작업지시에서 근거가 있는 보정을 작성하세요.");
      return;
    }
    open({
      title: "시간대 재배치 요청",
      description:
        "시간 비율에 따른 추정 후보입니다. 실제 생산시각을 복원한 값이 아니므로 근거를 확인해 주세요.",
      preview: (
        <Table heads={["시간대", "보정량"]}>
          {entries.map((e) => (
            <tr key={e.bucket}>
              <td>{time(e.bucket)}</td>
              <td className="number">
                {Number(e.delta) > 0 ? "+" : ""}
                {fmt(e.delta)} 개
              </td>
            </tr>
          ))}
        </Table>
      ),
      fields: [
        {
          name: "reason",
          label: "보정 사유",
          value: "통신 공백으로 수신 시간대에 몰린 생산량 재배치",
        },
        {
          name: "evidence",
          label: "검토 근거",
          type: "textarea",
          value:
            "가상 시나리오의 단절 구간·누적 카운터를 대조했습니다. 시간 비례 배분은 추정값입니다.",
        },
      ],
      submit: (b) =>
        api(`/orders/${f.order_id}/adjustments`, {
          ...b,
          entries,
          estimated: true,
          findingId: f.id,
        }),
    });
  }
  function manualCorrection(o: Row) {
    open({
      title: "근거 기반 수량 보정",
      description:
        "원시 기록은 유지됩니다. 감소는 음수로 입력하며, 다른 관리자의 승인이 필요합니다.",
      fields: [
        {
          name: "bucket",
          label: "대상 시간대",
          options: o.buckets.map((b: Row) => ({
            value: b.bucket,
            label: `${time(b.bucket)} · 현재 ${fmt(b.effective_qty)}개`,
          })),
          value: o.buckets[0]?.bucket,
        },
        { name: "delta", label: "변경량 (개)", type: "number", value: 1 },
        { name: "reason", label: "사유" },
        { name: "evidence", label: "근거", type: "textarea" },
      ],
      submit: (b) =>
        api(`/orders/${o.id}/adjustments`, {
          reason: b.reason,
          evidence: b.evidence,
          estimated: false,
          entries: [{ bucket: b.bucket, delta: Number(b.delta) }],
        }),
    });
  }
  function inspect(o: Row) {
    open({
      title: "생산 Lot 전수 판정",
      description:
        "합격·불합격·시험편·보류 합계가 유효 생산량과 같아야 합니다. 재검사는 기존 기록을 보존하고 새 판정으로 추가됩니다.",
      fields: [
        { name: "goodQty", label: "합격 수량", type: "number", value: o.effective_qty, min: 0 },
        { name: "badQty", label: "불합격 수량", type: "number", value: 0, min: 0 },
        { name: "sampleQty", label: "시험편 수량", type: "number", value: 0, min: 0 },
        { name: "holdQty", label: "보류 수량", type: "number", value: 0, min: 0 },
        {
          name: "defect",
          label: "관찰한 결함",
          options: [
            "NONE",
            "FLASH",
            "SHORT_SHOT",
            "CRACK",
            "DEFORMATION",
            "CAVITY_BLOCKED",
            "MATING_FAILURE",
          ].map((x) => ({
            value: x,
            label: (
              {
                NONE: "없음",
                FLASH: "버",
                SHORT_SHOT: "미성형",
                CRACK: "균열",
                DEFORMATION: "변형",
                CAVITY_BLOCKED: "삽입 공간 막힘",
                MATING_FAILURE: "체결 이상",
              } as Row
            )[x],
          })),
          value: "NONE",
        },
        {
          name: "note",
          label: "검사 근거·메모",
          type: "textarea",
          value: "가상 생산 Lot의 검사 결과입니다. 실제 제품 품질을 검증한 결과가 아닙니다.",
        },
      ],
      submit: (b) =>
        api(`/orders/${o.id}/inspections`, {
          ...b,
          defects: b.defect === "NONE" ? [] : [b.defect],
        }),
    });
  }
  async function exportData() {
    const s = REVIEW ? data : await api("/state");
    const blob = new Blob([JSON.stringify(s, null, 2)], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "trace-mes-evidence.json";
    a.click();
    URL.revokeObjectURL(url);
  }

  if (!token && !REVIEW)
    return (
      <div className="login-page">
        <div className="login-art">
          <div className="brand">
            <span className="brand-icon">
              <GitBranch />
            </span>
            trace<span className="brand-sub">MES</span>
          </div>
          <div>
            <div className="eyebrow">CONNECTOR HOUSING · DIGITAL FACTORY</div>
            <h1>
              생산의 숫자에
              <br />
              근거를 연결하다.
            </h1>
            <p>
              설비의 첫 신호부터 검사와 승인된 실적까지.
              <br />
              기록을 지키고, 변화를 설명하는 제조 실행 시스템.
            </p>
            <div className="flow-art">
              <span>원시 기록</span>
              <ArrowRight />
              <span>검토 · 승인</span>
              <ArrowRight />
              <span>유효 실적</span>
            </div>
          </div>
          <small>공개 산업 자료를 바탕으로 설계한 가상 공장 · 실제 양산 시스템 아님</small>
        </div>
        <div className="login-area">
          <form
            className="login-card"
            onSubmit={async (e) => {
              e.preventDefault();
              setBusy(true);
              try {
                const s = await api("/auth/login", login);
                sessionStorage.setItem("trace-token", s.token);
                setToken(s.token);
                setError("");
              } catch (e: any) {
                setError(e.message);
              } finally {
                setBusy(false);
              }
            }}
          >
            <div className="eyebrow">WORKSPACE ACCESS</div>
            <h2>Trace MES에 로그인</h2>
            <p>역할에 따라 생산·검토 업무를 이어가세요.</p>
            <div className="role-picks">
              {[
                ["manager", "관리자"],
                ["operator", "작업자"],
                ["reviewer", "검토 관리자"],
              ].map(([id, name]) => (
                <button
                  type="button"
                  className={login.username === id ? "selected" : ""}
                  onClick={() => setLogin({ ...login, username: id })}
                  key={id}
                >
                  {name}
                </button>
              ))}
            </div>
            <label>
              계정
              <input
                autoComplete="username"
                value={login.username}
                onChange={(e) => setLogin({ ...login, username: e.target.value })}
              />
            </label>
            <label>
              비밀번호
              <input
                type="password"
                autoComplete="current-password"
                value={login.password}
                onChange={(e) => setLogin({ ...login, password: e.target.value })}
              />
            </label>
            {error && <div className="error-box">{error}</div>}
            <button className="primary wide" disabled={busy}>
              {busy ? "로그인 중…" : "워크스페이스 열기"}
              <ArrowRight size={17} />
            </button>
            <div className="login-note">
              <ShieldCheck size={18} />
              <span>
                로컬 학습용 계정입니다.
                <br />
                보정 요청자와 승인자를 분리해 검증하세요.
              </span>
            </div>
          </form>
        </div>
      </div>
    );
  if (!data)
    return (
      <div className="loading">
        <RefreshCw className="spin" />
        <h2>공장 데이터를 불러오는 중</h2>
        {error && <p>{error}</p>}
        <button onClick={refresh}>다시 연결</button>
      </div>
    );
  const total = orders.reduce((n, o) => n + Number(o.effective_qty), 0),
    raw = orders.reduce((n, o) => n + Number(o.raw_qty), 0),
    packed = orders.reduce((n, o) => n + Number(o.packed_qty), 0);
  const filtered = orders.filter((o) =>
    (o.id + o.product_name).toLowerCase().includes(search.toLowerCase()),
  );
  const title = nav.find((n) => n[0] === page)?.[1];
  const orderSelect = (
    <select
      aria-label="작업지시 선택"
      value={order?.id || ""}
      onChange={(e) => setSelected(e.target.value)}
    >
      {orders.map((o) => (
        <option key={o.id} value={o.id}>
          {o.id} · {label[o.state]}
        </option>
      ))}
    </select>
  );
  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-icon">
            <GitBranch />
          </span>
          trace<span className="brand-sub">MES</span>
        </div>
        <div className="workspace">
          <span className="live-dot" />
          <div>
            Connector Factory<small>가상 하우징 생산라인</small>
          </div>
          <span className="workspace-tag">DEMO</span>
        </div>
        <div className="nav-label">WORKSPACE</div>
        <nav>
          {nav.map(([id, text, Icon]) => (
            <button
              key={id}
              className={page === id ? "active" : ""}
              onClick={() => {
                setPage(id);
                setError("");
              }}
            >
              <Icon size={19} />
              {text}
              {id === "findings" && openCount > 0 && <span className="nav-count">{openCount}</span>}
            </button>
          ))}
        </nav>
        <div className="sidebar-bottom">
          <div className="model-note">
            <ShieldCheck size={20} />
            <div>
              원본은 그대로, 변경은 이력으로<small>Traceable by design</small>
            </div>
          </div>
          <div className="profile">
            <div className="avatar">{admin ? "관" : "작"}</div>
            <div>
              {data.user.name}
              <small>
                {REVIEW
                  ? "읽기 전용 검토본"
                  : admin
                    ? "ADMIN · 검토 및 승인"
                    : "OPERATOR · 현장 기록"}
              </small>
            </div>
            {!REVIEW && (
              <button
                aria-label="로그아웃"
                onClick={() => {
                  api("/auth/logout", {}).catch(() => {});
                  sessionStorage.removeItem("trace-token");
                  setToken("");
                  setData(null);
                }}
              >
                <LogOut size={17} />
              </button>
            )}
          </div>
        </div>
      </aside>
      <main>
        <header className="topbar">
          <div>
            <span>워크스페이스</span>
            <ChevronRight size={14} />
            <strong>{title}</strong>
          </div>
          <div className="topbar-right">
            <span className="connection">
              <span className="live-dot" />
              {REVIEW ? "검토용 스냅샷" : "로컬 PostgreSQL 연결"}
            </span>
            <button className="icon-button" title="새로고침" onClick={refresh}>
              <RefreshCw size={17} />
            </button>
            <span className="avatar small">{admin ? "관" : "작"}</span>
          </div>
        </header>
        <div className="content">
          <div className="page-heading">
            <div>
              <div className="eyebrow">TRACE MES / {page.toUpperCase()}</div>
              <h1>{title}</h1>
              <p>
                {
                  (
                    {
                      overview: "생산실적과 데이터 신뢰성을 한눈에 확인하세요.",
                      orders: "작업 준비부터 완료까지, 생산 조건과 기록을 관리합니다.",
                      findings: "불확실한 데이터를 확인하고 근거 있는 보정으로 연결합니다.",
                      quality: "생산량과 검사 결과를 구분하고, 승인된 수량만 포장합니다.",
                      materials: "원자재 Lot과 건조 이력을 생산지시에 연결합니다.",
                      trace: "원자재에서 포장까지, 생산의 연결을 따라갑니다.",
                      simulator: "정상 생산과 예외 상황을 재현해 업무 규칙을 검증합니다.",
                      sources: "공개 자료의 사실, 프로젝트의 가정, 구현 범위를 비교하세요.",
                    } as Row
                  )[page]
                }
              </p>
            </div>
            <div className="actions">
              {page === "overview" && (
                <button onClick={exportData}>
                  <ArrowDownToLine size={16} />
                  근거 내보내기
                </button>
              )}
              {page === "orders" && admin && (
                <button className="primary" onClick={newOrder}>
                  <Plus size={16} />
                  작업지시 등록
                </button>
              )}
            </div>
          </div>
          {REVIEW && (
            <div className="review-banner">
              <FileText size={18} />
              <span>
                <strong>읽기 전용 검토 사이트</strong> · 가상 시나리오의 저장된 결과입니다.
                생산·승인 실행은 제공된 로컬 Spring·PostgreSQL 앱에서 가능합니다.
              </span>
            </div>
          )}
          {error && (
            <div className="error-box" role="alert">
              <TriangleAlert size={18} />
              {error}
              <button aria-label="오류 닫기" onClick={() => setError("")}>
                <X size={16} />
              </button>
            </div>
          )}
          {page === "overview" && (
            <>
              <section className="metrics">
                <Metric
                  title="유효 생산량"
                  value={fmt(total)}
                  unit="개"
                  detail={`원시 기록 ${fmt(raw)}개 + 승인 보정`}
                  icon={<Factory />}
                />
                <Metric
                  title="검토가 필요한 데이터"
                  value={fmt(openCount)}
                  unit="건"
                  detail="생산 불량과 별도로 관리합니다"
                  icon={<Activity />}
                  warn={openCount > 0}
                />
                <Metric
                  title="승인 대기 보정"
                  value={fmt(data.adjustments.filter((a: Row) => a.state === "REQUESTED").length)}
                  unit="건"
                  detail="요청자와 다른 관리자가 승인"
                  icon={<ClipboardCheck />}
                />
                <Metric
                  title="포장 완료"
                  value={fmt(packed)}
                  unit="개"
                  detail="검사·출하 승인을 통과한 수량"
                  icon={<Package />}
                />
              </section>
              <div className="overview-grid">
                <section className="panel">
                  <div className="panel-head">
                    <div>
                      <h2>생산라인 현황</h2>
                      <p>설비 상태와 통신 상태를 분리해 확인합니다.</p>
                    </div>
                    <span className="subtle">{data.machines.length} MACHINES</span>
                  </div>
                  <div className="machine-grid">
                    {data.machines.map((m: Row) => {
                      const active = orders.find((o) => o.id === m.active_order_id);
                      return (
                        <div className="machine-card" key={m.id}>
                          <div className="machine-top">
                            <div className="machine-icon">
                              <Factory size={24} />
                            </div>
                            <Badge value={active?.state || "IDLE"} />
                          </div>
                          <h3>
                            {m.name}
                            <span>{m.id}</span>
                          </h3>
                          <div className="machine-stat">
                            <span>진행 작업</span>
                            <strong>{active?.id || "진행 지시 없음"}</strong>
                          </div>
                          <div className="machine-stat">
                            <span>데이터 연결</span>
                            <span className="inline">
                              <Wifi size={14} />
                              {label[m.connection] || m.connection}
                            </span>
                          </div>
                          <div className="machine-foot">최근 수신 {time(m.last_received)}</div>
                        </div>
                      );
                    })}
                  </div>
                  <div className="note-line">
                    <ShieldCheck size={15} />
                    수신 지연은 설비 정지를 의미하지 않습니다.
                  </div>
                </section>
                <section className="panel flow-panel">
                  <div className="panel-head">
                    <div>
                      <h2>생산 기록의 흐름</h2>
                      <p>각 단계의 근거가 다음 단계로 이어집니다.</p>
                    </div>
                    <GitBranch size={22} />
                  </div>
                  {[
                    ["01", "자재 · 생산 준비", "Lot와 건조 배치 확인"],
                    ["02", "원시 데이터 수집", "중복·단위·순번 검증"],
                    ["03", "검토 · 보정 승인", "원본 보존과 변경 이력"],
                    ["04", "검사 · 추적 · 포장", "합격 수량과 Lot 연결"],
                  ].map(([n, t, d], i) => (
                    <div className="flow-step" key={n}>
                      <span>{n}</span>
                      <div>
                        <strong>{t}</strong>
                        <small>{d}</small>
                      </div>
                      {i === 2 ? <Activity size={18} /> : <Check size={16} />}
                    </div>
                  ))}
                </section>
              </div>
              <section className="panel">
                <div className="panel-head">
                  <div>
                    <h2>최근 작업지시</h2>
                    <p>시간대 실적과 검사 상태를 함께 살펴보세요.</p>
                  </div>
                  <button className="text-button" onClick={() => setPage("orders")}>
                    전체 보기
                    <ArrowRight size={15} />
                  </button>
                </div>
                {orders.length ? (
                  <Table
                    heads={[
                      "작업지시 / 제품",
                      "설비",
                      "생산 상태",
                      "유효 실적",
                      "계획 대비",
                      "검사 · 출하",
                    ]}
                  >
                    {orders.slice(0, 5).map((o) => (
                      <tr key={o.id} onClick={() => selectOrder(o.id)} className="clickable">
                        <td>
                          <strong>{o.id}</strong>
                          <small>{o.product_name}</small>
                        </td>
                        <td>{o.machine_id}</td>
                        <td>
                          <Badge value={o.state} />
                        </td>
                        <td className="number">
                          {fmt(o.effective_qty)} <span className="muted">개</span>
                        </td>
                        <td>
                          <div className="progress">
                            <i
                              style={{
                                width: Math.min(100, (o.effective_qty / o.plan_qty) * 100) + "%",
                              }}
                            />
                          </div>
                          <small>{((o.effective_qty / o.plan_qty) * 100).toFixed(1)}%</small>
                        </td>
                        <td>
                          <Badge value={o.release_state} />
                        </td>
                      </tr>
                    ))}
                  </Table>
                ) : (
                  <Empty text="시뮬레이터에서 첫 생산을 실행해 보세요." />
                )}
              </section>
            </>
          )}

          {page === "orders" && (
            <>
              <div className="toolbar">
                <label className="search">
                  <Search size={17} />
                  <input
                    placeholder="작업지시 또는 제품 검색"
                    value={search}
                    onChange={(e) => setSearch(e.target.value)}
                  />
                </label>
                <span>{filtered.length}개 지시</span>
              </div>
              <div className="order-layout">
                <section className="panel order-list">
                  {filtered.length ? (
                    filtered.map((o) => (
                      <button
                        key={o.id}
                        className={"order-item " + (order?.id === o.id ? "selected" : "")}
                        onClick={() => setSelected(o.id)}
                      >
                        <div>
                          <strong>{o.id}</strong>
                          <Badge value={o.state} />
                        </div>
                        <p>{o.product_name}</p>
                        <div>
                          <span>{o.machine_id}</span>
                          <strong>
                            {fmt(o.effective_qty)} <small>/ {fmt(o.plan_qty)}개</small>
                          </strong>
                        </div>
                      </button>
                    ))
                  ) : (
                    <Empty />
                  )}
                </section>
                <section className="panel order-detail">
                  {order ? (
                    <>
                      <div className="panel-head">
                        <div>
                          <span className="eyebrow">WORK ORDER</span>
                          <h2>{order.id}</h2>
                        </div>
                        <Badge value={order.state} />
                      </div>
                      <div className="detail-kv">
                        {[
                          ["제품", order.product_name],
                          ["금형 / 캐비티", `${order.mold_id} / ${order.cavity_count}개`],
                          ["기준 사이클", `${order.cycle_sec}초 · 가상 조건`],
                          ["레시피", order.recipe_revision],
                        ].map(([k, v]) => (
                          <div key={k}>
                            <small>{k}</small>
                            <strong>{v}</strong>
                          </div>
                        ))}
                      </div>
                      <div className="order-actions">
                        {order.state === "PLANNED" && (
                          <>
                            <button onClick={() => charge(order)}>자재 투입</button>
                            <button
                              className="primary"
                              onClick={() =>
                                fire(
                                  () => api(`/orders/${order.id}/actions/start`, {}),
                                  "작업지시를 시작했습니다.",
                                )
                              }
                              disabled={busy}
                            >
                              <Play size={15} />
                              생산 시작
                            </button>
                            {admin && (
                              <button
                                onClick={() =>
                                  fire(() => api(`/orders/${order.id}/actions/cancel`, {}))
                                }
                                disabled={busy}
                              >
                                취소
                              </button>
                            )}
                          </>
                        )}
                        {order.state === "RUNNING" && (
                          <button
                            onClick={() => fire(() => api(`/orders/${order.id}/actions/pause`, {}))}
                          >
                            일시정지
                          </button>
                        )}
                        {order.state === "PAUSED" && (
                          <button
                            onClick={() =>
                              fire(() => api(`/orders/${order.id}/actions/resume`, {}))
                            }
                          >
                            재개
                          </button>
                        )}
                        {["RUNNING", "PAUSED"].includes(order.state) && (
                          <button
                            className="primary"
                            onClick={() =>
                              fire(() => api(`/orders/${order.id}/actions/complete`, {}))
                            }
                          >
                            작업 완료
                          </button>
                        )}
                        {order.buckets.length > 0 && (
                          <button onClick={() => manualCorrection(order)}>수량 보정 요청</button>
                        )}
                        <button
                          onClick={async () => {
                            try {
                              setEvents(REVIEW ? [] : await api(`/orders/${order.id}/events`));
                            } catch (e: any) {
                              setError(e.message);
                            }
                          }}
                        >
                          원시 이벤트
                        </button>
                      </div>
                      <div className="mini-metrics">
                        <div>
                          <small>원시 생산량</small>
                          <strong>
                            {fmt(order.raw_qty)}
                            <em>개</em>
                          </strong>
                        </div>
                        <div>
                          <small>승인 보정량</small>
                          <strong>
                            {order.effective_qty - order.raw_qty > 0 ? "+" : ""}
                            {fmt(order.effective_qty - order.raw_qty)}
                            <em>개</em>
                          </strong>
                        </div>
                        <div>
                          <small>유효 생산량</small>
                          <strong>
                            {fmt(order.effective_qty)}
                            <em>개</em>
                          </strong>
                        </div>
                      </div>
                      <div className="section-title">
                        <h3>시간대 실적</h3>
                        <span>원천 시각 기준 · KST</span>
                      </div>
                      <Table heads={["시간대", "원시", "승인 보정", "유효"]}>
                        {order.buckets.map((b: Row) => (
                          <tr key={b.bucket}>
                            <td>{time(b.bucket)}</td>
                            <td>{fmt(b.raw_qty)}</td>
                            <td className={b.delta ? "accent" : ""}>
                              {b.delta > 0 ? "+" : ""}
                              {fmt(b.delta)}
                            </td>
                            <td className="number">{fmt(b.effective_qty)}</td>
                          </tr>
                        ))}
                      </Table>
                      <div className="note-line">
                        시간대 비례 재배치는 승인된 추정치이며 실제 생산 시각의 확정 복원이
                        아닙니다.
                      </div>
                      <div className="section-title">
                        <h3>투입 자재</h3>
                      </div>
                      {data.charges
                        .filter((c: Row) => c.order_id === order.id)
                        .map((c: Row) => (
                          <div className="charge-line" key={c.id}>
                            <Boxes size={18} />
                            <strong>{c.lot_id}</strong>
                            <span>{c.qty_kg} kg</span>
                            <small>건조 {c.drying_id}</small>
                          </div>
                        ))}
                    </>
                  ) : (
                    <Empty text="작업지시를 등록하거나 시뮬레이터를 실행하세요." />
                  )}
                </section>
              </div>
            </>
          )}

          {page === "findings" && (
            <>
              <div className="guide-strip">
                <ShieldCheck />
                <div>
                  <strong>조치 완료와 숫자 보정은 별도 절차입니다.</strong>
                  <p>
                    발견 사항을 조사하고, 근거가 있을 때 보정을 요청하세요. 요청자와 다른 관리자가
                    승인합니다.
                  </p>
                </div>
              </div>
              <section className="panel">
                <div className="panel-head">
                  <div>
                    <h2>데이터 검토 사항</h2>
                    <p>공정 불량과 구분되는 데이터 신뢰성 기록</p>
                  </div>
                  <span className="badge open">{openCount}건 미해결</span>
                </div>
                {data.findings.length ? (
                  <div className="finding-list">
                    {data.findings.map((f: Row) => (
                      <div className="finding" key={f.id}>
                        <div
                          className={"finding-icon " + (f.state === "RESOLVED" ? "resolved" : "")}
                        >
                          <Activity size={21} />
                        </div>
                        <div className="finding-main">
                          <div>
                            <strong>{label[f.code] || f.code}</strong>
                            <Badge value={f.state} />
                            <span className="subtle">{f.order_id}</span>
                          </div>
                          <p>{f.message}</p>
                          {f.details?.from && (
                            <small>
                              {time(f.details.from)} → {time(f.details.to)} · 복구{" "}
                              {fmt(f.details.pieces)}개
                            </small>
                          )}
                        </div>
                        <div className="finding-actions">
                          {f.state !== "RESOLVED" &&
                            f.details?.candidate &&
                            Object.keys(f.details.candidate).length > 0 && (
                              <button onClick={() => correction(f)}>
                                재배치 요청
                                <ArrowUpRight size={14} />
                              </button>
                            )}
                          <button
                            className="text-button"
                            onClick={() =>
                              open({
                                title: "발견 사항 검토",
                                fields: [
                                  {
                                    name: "state",
                                    label: "처리",
                                    options: (admin
                                      ? ["ACKNOWLEDGED", "RESOLVED", "DISMISSED"]
                                      : ["ACKNOWLEDGED"]
                                    ).map((s) => ({ value: s, label: label[s] })),
                                    value: "ACKNOWLEDGED",
                                  },
                                  { name: "reason", label: "판단 근거", type: "textarea" },
                                ],
                                submit: (b) => api("/findings/" + f.id, b),
                              })
                            }
                          >
                            검토 기록
                          </button>
                          <button
                            className="text-button"
                            onClick={() =>
                              open({
                                title: "조사 티켓 등록",
                                fields: [
                                  {
                                    name: "title",
                                    label: "조사 내용",
                                    value: label[f.code] + " 원인 확인",
                                  },
                                ],
                                submit: (b) =>
                                  api("/issues", { ...b, orderId: f.order_id, findingId: f.id }),
                              })
                            }
                          >
                            조사 티켓
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>
                ) : (
                  <Empty text="데이터 검토 사항이 없습니다." />
                )}
              </section>
              <section className="panel">
                <div className="panel-head">
                  <div>
                    <h2>보정 요청 · 승인</h2>
                    <p>승인된 변경량만 실적에 반영됩니다.</p>
                  </div>
                </div>
                {data.adjustments.length ? (
                  <Table heads={["작업지시 / 사유", "요청자", "보정 내용", "상태", "검토"]}>
                    {data.adjustments.map((a: Row) => (
                      <tr key={a.id}>
                        <td>
                          <strong>{a.order_id}</strong>
                          <small>{a.reason}</small>
                          <small>근거: {a.evidence}</small>
                        </td>
                        <td>{a.requested_by}</td>
                        <td>
                          {a.entries.map((e: Row) => (
                            <div className="correction-entry" key={e.id}>
                              {time(e.bucket)}{" "}
                              <strong>
                                {e.delta > 0 ? "+" : ""}
                                {fmt(e.delta)}
                              </strong>
                            </div>
                          ))}
                          {a.estimated && <small>시간 비율 추정</small>}
                        </td>
                        <td>
                          <Badge value={a.state} />
                          {a.approved_by && <small>{a.approved_by}</small>}
                        </td>
                        <td>
                          {a.state === "REQUESTED" && admin ? (
                            <button
                              disabled={a.requested_by === data.user.id}
                              onClick={() =>
                                open({
                                  title: "보정 검토",
                                  description:
                                    "현재 실적이 요청 당시와 같을 때만 승인됩니다. 승인 후 기존 검사·출하 승인을 다시 확인해야 합니다.",
                                  fields: [
                                    {
                                      name: "action",
                                      label: "판정",
                                      options: [
                                        { value: "approve", label: "승인" },
                                        { value: "reject", label: "반려" },
                                      ],
                                      value: "approve",
                                    },
                                    {
                                      name: "note",
                                      label: "검토 의견",
                                      type: "textarea",
                                      value: "원시 기록과 보정 근거를 대조했습니다.",
                                    },
                                  ],
                                  submit: (b) => api(`/adjustments/${a.id}/review`, b),
                                })
                              }
                            >
                              {a.requested_by === data.user.id ? "자기 승인 불가" : "검토하기"}
                            </button>
                          ) : (
                            <small>{a.review_note || "관리자 검토 대기"}</small>
                          )}
                        </td>
                      </tr>
                    ))}
                  </Table>
                ) : (
                  <Empty text="등록된 보정 요청이 없습니다." />
                )}
              </section>
              <IssuePanel issues={data.issues} open={open} api={api} />
            </>
          )}

          {page === "quality" && (
            <>
              <div className="toolbar">
                {orderSelect}
                <span>전수 수량 판정 · 데모 정책</span>
              </div>
              {order ? (
                <>
                  <section className="panel">
                    <div className="panel-head">
                      <div>
                        <h2>{order.id} · 검사 판정</h2>
                        <p>생산 완료 후 검사하고 관리자가 출하를 승인합니다.</p>
                      </div>
                      <Badge value={order.release_state} />
                    </div>
                    <div className="quality-flow">
                      {[
                        ["유효 생산", order.effective_qty],
                        ["합격", order.inspection?.good_qty],
                        ["불합격", order.inspection?.bad_qty],
                        ["시험편", order.inspection?.sample_qty],
                        ["보류", order.inspection?.hold_qty],
                        ["포장 완료", order.packed_qty],
                      ].map(([k, v]) => (
                        <div key={k}>
                          <small>{k}</small>
                          <strong>
                            {fmt(v)}
                            <em>개</em>
                          </strong>
                        </div>
                      ))}
                    </div>
                    <div className="order-actions">
                      <button
                        className="primary"
                        disabled={order.state !== "COMPLETED"}
                        onClick={() => inspect(order)}
                      >
                        <ClipboardCheck size={16} />
                        검사 기록
                      </button>
                      {admin && (
                        <button
                          disabled={order.state !== "COMPLETED"}
                          onClick={() =>
                            fire(
                              () => api(`/orders/${order.id}/release`, {}),
                              "출하를 승인했습니다.",
                            )
                          }
                        >
                          <ShieldCheck size={16} />
                          출하 승인
                        </button>
                      )}
                      <button
                        disabled={order.release_state !== "RELEASED"}
                        onClick={() =>
                          open({
                            title: "포장 등록",
                            description:
                              "합격 수량을 초과하거나 보류 자재를 사용한 제품은 포장할 수 없습니다.",
                            fields: [
                              {
                                name: "qty",
                                label: "포장 수량 (개)",
                                type: "number",
                                value: Math.max(
                                  1,
                                  (order.inspection?.good_qty || 0) - order.packed_qty,
                                ),
                                min: 1,
                              },
                            ],
                            submit: (b) => api(`/orders/${order.id}/packages`, b),
                          })
                        }
                      >
                        <Package size={16} />
                        포장 등록
                      </button>
                    </div>
                    {order.inspection && (
                      <div className="inspection-note">
                        <strong>최근 검사</strong>
                        <p>{order.inspection.note}</p>
                        <small>
                          {order.inspection.inspector} · {time(order.inspection.created_at)} · 실적
                          버전 {order.inspection.order_revision}
                        </small>
                        {order.inspection.order_revision !== order.revision && (
                          <p className="warning-text">
                            검사 후 실적이 변경됐습니다. 검사 수량을 다시 확인하세요.
                          </p>
                        )}
                      </div>
                    )}
                  </section>
                  <section className="panel">
                    <div className="panel-head">
                      <h2>포장 · 라벨 이력</h2>
                    </div>
                    {data.packages.filter((p: Row) => p.order_id === order.id).length ? (
                      <Table heads={["포장 ID", "수량", "등록 시각", "라벨 버전", "작업"]}>
                        {data.packages
                          .filter((p: Row) => p.order_id === order.id)
                          .map((p: Row) => (
                            <tr key={p.id}>
                              <td>
                                <strong>{p.id}</strong>
                              </td>
                              <td>{fmt(p.qty)}개</td>
                              <td>{time(p.created_at)}</td>
                              <td>v{p.label_revision}</td>
                              <td>
                                <button
                                  onClick={() =>
                                    open({
                                      title: "라벨 재출력 기록",
                                      description:
                                        "기존 라벨은 무효화됩니다. 이 기능은 버전 기록이며 실제 프린터와 연결되지 않았습니다.",
                                      fields: [{ name: "reason", label: "재출력 사유" }],
                                      submit: (b) => api(`/packages/${p.id}/reprint`, b),
                                    })
                                  }
                                >
                                  재출력 기록
                                </button>
                              </td>
                            </tr>
                          ))}
                      </Table>
                    ) : (
                      <Empty text="포장된 제품이 없습니다." />
                    )}
                  </section>
                </>
              ) : (
                <Empty />
              )}
            </>
          )}

          {page === "materials" && (
            <>
              <div className="actions material-actions">
                {admin && (
                  <button
                    onClick={() =>
                      open({
                        title: "원자재 입고",
                        fields: [
                          { name: "grade", label: "재질 등급", value: "PBT-DEMO" },
                          { name: "supplierLot", label: "공급사 Lot" },
                          {
                            name: "qtyKg",
                            label: "입고량 (kg)",
                            type: "number",
                            value: 100,
                            min: 0.001,
                            step: "0.001",
                          },
                        ],
                        submit: (b) => api("/materials", b),
                      })
                    }
                  >
                    <Plus size={16} />
                    입고 등록
                  </button>
                )}
                <button
                  className="primary"
                  onClick={() =>
                    open({
                      title: "건조 결과 기록",
                      description:
                        "DEMO-R1: 240분 이상, 100~120°C, 수분 0.04% 이하. 실제 재질의 승인 조건이 아닌 가상 정책입니다.",
                      fields: [
                        {
                          name: "lotId",
                          label: "자재 Lot",
                          options: data.materials.map((l: Row) => ({ value: l.id, label: l.id })),
                          value: "RESIN-001",
                        },
                        {
                          name: "minutes",
                          label: "건조 시간 (분)",
                          type: "number",
                          value: 240,
                          min: 1,
                        },
                        {
                          name: "temperature",
                          label: "온도 (°C)",
                          type: "number",
                          value: 110,
                          step: "0.1",
                        },
                        {
                          name: "moisture",
                          label: "측정 수분 (%)",
                          type: "number",
                          value: 0.03,
                          min: 0,
                          step: "0.001",
                        },
                      ],
                      submit: (b) => api("/drying", b),
                    })
                  }
                >
                  <Plus size={16} />
                  건조 기록
                </button>
              </div>
              <section className="panel">
                <div className="panel-head">
                  <div>
                    <h2>원자재 Lot</h2>
                    <p>수지 수량은 kg로 관리합니다. 생산 개수와 직접 합산하지 않습니다.</p>
                  </div>
                </div>
                <Table
                  heads={[
                    "Lot / 공급사 Lot",
                    "재질 등급",
                    "입고량",
                    "투입량",
                    "잔량",
                    "상태",
                    "관리",
                  ]}
                >
                  {data.materials.map((l: Row) => (
                    <tr key={l.id}>
                      <td>
                        <strong>{l.id}</strong>
                        <small>{l.supplier_lot}</small>
                      </td>
                      <td>{l.grade}</td>
                      <td>{l.received_kg} kg</td>
                      <td>{l.used_kg} kg</td>
                      <td className="number">{Number(l.received_kg - l.used_kg).toFixed(3)} kg</td>
                      <td>
                        <Badge value={l.status} />
                      </td>
                      <td>
                        {admin && (
                          <button
                            onClick={() =>
                              open({
                                title: "Lot 사용 상태",
                                fields: [
                                  {
                                    name: "status",
                                    label: "상태",
                                    options: ["AVAILABLE", "HOLD", "REJECTED"].map((s) => ({
                                      value: s,
                                      label: label[s],
                                    })),
                                    value: l.status,
                                  },
                                  { name: "reason", label: "변경 사유" },
                                ],
                                submit: (b) => api(`/materials/${l.id}/status`, b),
                              })
                            }
                          >
                            상태 변경
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </Table>
              </section>
              <section className="panel">
                <div className="panel-head">
                  <h2>건조 배치</h2>
                  <span className="subtle">조건은 데모 가정입니다.</span>
                </div>
                <Table heads={["배치", "자재 Lot", "시간", "온도", "수분", "판정"]}>
                  {data.drying.map((d: Row) => (
                    <tr key={d.id}>
                      <td>{d.id}</td>
                      <td>{d.lot_id}</td>
                      <td>{d.minutes}분</td>
                      <td>{d.temperature}°C</td>
                      <td>{d.moisture}%</td>
                      <td>
                        <Badge value={d.status} />
                      </td>
                    </tr>
                  ))}
                </Table>
              </section>
            </>
          )}

          {page === "trace" && (
            <>
              <section className="panel trace-search">
                <GitBranch size={30} />
                <div>
                  <h2>Lot의 시작과 도착점을 찾으세요.</h2>
                  <p>원자재 Lot · 작업지시 · 포장 ID 중 하나를 입력하세요.</p>
                  <form
                    onSubmit={async (e) => {
                      e.preventDefault();
                      try {
                        if (REVIEW) {
                          setTrace({
                            query,
                            orders: orders
                              .filter(
                                (o) =>
                                  o.id === query ||
                                  data.charges.some(
                                    (c: Row) => c.order_id === o.id && c.lot_id === query,
                                  ) ||
                                  data.packages.some(
                                    (p: Row) => p.order_id === o.id && p.id === query,
                                  ),
                              )
                              .map((o) => ({
                                ...o,
                                materials: data.charges
                                  .filter((c: Row) => c.order_id === o.id)
                                  .map((c: Row) => ({
                                    ...data.materials.find((l: Row) => l.id === c.lot_id),
                                    ...c,
                                  })),
                                packages: data.packages.filter((p: Row) => p.order_id === o.id),
                              })),
                          });
                        } else setTrace(await api("/trace?query=" + encodeURIComponent(query)));
                      } catch (e: any) {
                        setError(e.message);
                      }
                    }}
                  >
                    <input
                      aria-label="추적 ID"
                      value={query}
                      onChange={(e) => setQuery(e.target.value)}
                      placeholder="예: RESIN-001"
                    />
                    <button className="primary">
                      <Search size={17} />
                      추적하기
                    </button>
                  </form>
                </div>
              </section>
              {trace && (
                <section className="panel">
                  <div className="panel-head">
                    <h2>추적 결과 · {trace.query}</h2>
                    <span>{trace.orders.length}개 작업 연결</span>
                  </div>
                  {trace.orders.length ? (
                    trace.orders.map((o: Row) => (
                      <div className="genealogy" key={o.id}>
                        <div className="gene-node">
                          <span className="eyebrow">MATERIAL</span>
                          {o.materials.map((m: Row) => (
                            <div key={m.lot_id || m.id}>
                              <strong>{m.lot_id || m.id}</strong>
                              <small>
                                {m.qty_kg} kg · {label[m.status]}
                              </small>
                              <small>건조 {m.drying_id}</small>
                            </div>
                          ))}
                        </div>
                        <ArrowRight className="gene-arrow" />
                        <button
                          className="gene-node production-node"
                          onClick={() => selectOrder(o.id)}
                        >
                          <span className="eyebrow">PRODUCTION LOT</span>
                          <strong>{o.id}</strong>
                          <small>
                            {fmt(o.effective_qty)}개 · {o.machine_id}
                          </small>
                          <Badge value={o.release_state} />
                        </button>
                        <ArrowRight className="gene-arrow" />
                        <div className="gene-node">
                          <span className="eyebrow">PACKAGES</span>
                          {o.packages.length ? (
                            o.packages.map((p: Row) => (
                              <div key={p.id}>
                                <strong>{p.id}</strong>
                                <small>
                                  {fmt(p.qty)}개 · 라벨 v{p.label_revision}
                                </small>
                              </div>
                            ))
                          ) : (
                            <small>아직 포장되지 않았습니다.</small>
                          )}
                        </div>
                      </div>
                    ))
                  ) : (
                    <Empty text="해당 ID에 연결된 생산 기록이 없습니다." />
                  )}
                  <div className="note-line">
                    추적 정밀도: Lot·작업지시·포장 단위. 개별 하우징의 이력은 생성하지 않습니다.
                  </div>
                </section>
              )}
            </>
          )}

          {page === "simulator" && (
            <>
              <div className="simulation-hero">
                <div>
                  <span className="eyebrow">REPRODUCIBLE SCENARIOS</span>
                  <h2>
                    예외를 만들고,
                    <br />
                    처리 결과를 확인하세요.
                  </h2>
                  <p>
                    08:03~10:00의 가상 생산을 빠르게 재생합니다.
                    <br />
                    실제 설비를 제어하지 않으며, 매 실행은 새 작업지시로 남습니다.
                  </p>
                </div>
                <div className="sim-diagram">
                  <span>
                    <Factory />
                    설비 신호
                  </span>
                  <ArrowRight />
                  <span>
                    <Database />
                    원본 보존
                  </span>
                  <ArrowRight />
                  <span>
                    <ShieldCheck />
                    검증·추적
                  </span>
                </div>
              </div>
              <div className="scenario-grid">
                {[
                  [
                    "normal",
                    "01",
                    "정상 생산",
                    "4캐비티 · 30초 사이클. 정상적인 수집과 실적 집계를 확인합니다.",
                    "원시 실적 합계 936개",
                  ],
                  [
                    "gap",
                    "02",
                    "통신 공백 · 복구",
                    "08:45~09:15 단절 후 누적 수량이 09시에 몰리는 상황입니다.",
                    "336 / 600 → 보정 후 456 / 480",
                  ],
                  [
                    "reset",
                    "03",
                    "카운터 초기화",
                    "생산 중 카운터가 감소합니다. 감소 구간은 자동으로 더하지 않습니다.",
                    "COUNTER_RESET 발견 사항",
                  ],
                  [
                    "spike",
                    "04",
                    "설명되지 않는 급증",
                    "짧은 수신 간격에 60숏이 추가됩니다. 실적은 보존하고 검토 표시합니다.",
                    "COUNT_SPIKE 발견 사항",
                  ],
                ].map(([mode, n, title, desc, expected]) => (
                  <article className="scenario-card" key={mode}>
                    <div className="scenario-number">
                      {n}
                      <FlaskConical size={22} />
                    </div>
                    <h3>{title}</h3>
                    <p>{desc}</p>
                    <div className="expected">
                      <CheckCircle2 size={15} />
                      {expected}
                    </div>
                    <button
                      className={mode === "gap" ? "primary wide" : "wide"}
                      disabled={busy || (!admin && !REVIEW)}
                      onClick={() =>
                        fire(async () => {
                          const r = await api("/demo/scenario", { mode });
                          setSelected(r.orderId);
                          setPage("orders");
                          return r;
                        }, "가상 생산을 완료했습니다. 원시 기록과 검토 사항을 확인하세요.")
                      }
                    >
                      <Play size={15} />
                      {busy ? "시나리오 실행 중…" : "시나리오 실행"}
                    </button>
                  </article>
                ))}
              </div>
              <section className="panel">
                <div className="panel-head">
                  <h2>권장 검토 순서</h2>
                </div>
                <ol className="checklist">
                  <li>관리자로 통신 공백 시나리오를 실행하고 시간대 실적을 확인합니다.</li>
                  <li>작업자로 로그인해 데이터 검토에서 재배치 보정을 요청합니다.</li>
                  <li>관리자로 돌아와 근거를 확인하고 보정을 승인합니다.</li>
                  <li>합계 936개가 유지되는지 확인하고 검사·출하 승인·포장을 진행합니다.</li>
                  <li>RESIN-001로 추적해 생산지시와 포장 묶음의 연결을 확인합니다.</li>
                </ol>
              </section>
            </>
          )}

          {page === "sources" && (
            <>
              <div className="evidence-intro">
                <div>
                  <span className="eyebrow">EVIDENCE, NOT ASSUMPTIONS</span>
                  <h2>
                    무엇을 참고했고,
                    <br />
                    어디까지 구현했는가.
                  </h2>
                  <p>
                    사실과 가정을 구분해야 데이터의 의미도 명확해집니다.
                    <br />
                    출처를 열어 설계의 적용 범위를 직접 비교할 수 있습니다.
                  </p>
                </div>
                <div className="scope-box">
                  <strong>이 MVP의 범위</strong>
                  <p>
                    가상 비밀봉 하우징 · 단일 자재 Lot · 4캐비티 금형 · 전수 수량 판정 ·
                    작업자/관리자 승인 · Lot 단위 추적
                  </p>
                  <small>
                    실제 양산 공정, 제품 인증, 실제 PLC 연결, 업체 DB 복제는 포함하지 않습니다.
                  </small>
                </div>
              </div>
              <div className="source-grid">
                {sources.map((s) => (
                  <article className="source-card" key={s.title}>
                    <span className="source-tag">{s.tag}</span>
                    <a href={s.url} target="_blank" rel="noreferrer">
                      <h3>{s.title}</h3>
                      <ArrowUpRight size={18} />
                    </a>
                    <div>
                      <small>공개 자료에서 확인한 내용</small>
                      <p>{s.fact}</p>
                    </div>
                    <div>
                      <small>이 프로젝트에 적용한 범위</small>
                      <p>{s.apply}</p>
                    </div>
                  </article>
                ))}
              </div>
              <section className="panel">
                <div className="panel-head">
                  <h2>검토할 가정과 한계</h2>
                </div>
                <Table heads={["구분", "현재 정책", "검증 범위"]}>
                  {[
                    [
                      "시간대 귀속",
                      "원천 작업 ID·UTC 시각을 명시, KST 집계",
                      "시뮬레이터 시계가 신뢰 가능하다는 가정",
                    ],
                    [
                      "수량 재배치",
                      "공백 시간 비율로 후보를 만들고 승인",
                      "실제 생산 속도를 복원하지 않음",
                    ],
                    [
                      "자재 소비",
                      "시작 전 단일 Lot를 kg로 투입",
                      "혼합·재분쇄·중간 보충은 후속 범위",
                    ],
                    [
                      "검사",
                      "완료 후 합격/불합격/시험편/보류 전수 판정",
                      "실제 측정 장비·치수 공차 미연동",
                    ],
                    [
                      "원본 보존",
                      "이벤트·검사·감사·스냅샷 변경 금지",
                      "PostgreSQL 트리거와 통합 테스트",
                    ],
                    ["인증", "1시간 서버 세션·역할 분리", "로컬 데모 계정, 실제 운영 계정 아님"],
                  ].map((r) => (
                    <tr key={r[0]}>
                      {r.map((c) => (
                        <td key={c}>{c}</td>
                      ))}
                    </tr>
                  ))}
                </Table>
              </section>
            </>
          )}
          <footer>
            <span>
              TRACE MES <i />
              공개 자료 기반 가상 공장
            </span>
            <span>원본 보존 · 근거 검토 · 변경 추적</span>
          </footer>
        </div>
      </main>
      {toast && (
        <div className="toast" role="status">
          <CheckCircle2 size={18} />
          {toast}
          <button aria-label="알림 닫기" onClick={() => setToast("")}>
            <X size={15} />
          </button>
        </div>
      )}
      {busy && <div className="busy-bar" />}
      {form && (
        <FormModal
          form={form}
          error={error}
          busy={busy}
          close={() => setForm(null)}
          submit={async (b) => {
            try {
              await action(() => form.submit(b));
              setForm(null);
            } catch {}
          }}
        />
      )}
      {events && (
        <div className="modal-backdrop">
          <section className="modal wide-modal">
            <div className="modal-head">
              <div>
                <h2>원시 이벤트</h2>
                <p>최근 원천 시각 순 200건 · 수정·삭제 불가</p>
              </div>
              <button aria-label="닫기" onClick={() => setEvents(null)}>
                <X size={20} />
              </button>
            </div>
            {events.length ? (
              <Table heads={["순번", "원천 시각", "카운터", "반영 개수", "처리"]}>
                {events.map((e) => (
                  <tr key={e.id}>
                    <td>{e.source_seq}</td>
                    <td>{time(e.source_at)}</td>
                    <td>
                      {e.counter_value} {e.counter_kind}
                    </td>
                    <td>{e.pieces}</td>
                    <td>{e.disposition}</td>
                  </tr>
                ))}
              </Table>
            ) : (
              <Empty
                text={
                  REVIEW
                    ? "개별 이벤트는 로컬 앱에서 조회할 수 있습니다."
                    : "수신된 이벤트가 없습니다."
                }
              />
            )}
          </section>
        </div>
      )}
    </div>
  );
}
function Metric({
  title,
  value,
  unit,
  detail,
  icon,
  warn = false,
}: {
  title: string;
  value: string;
  unit: string;
  detail: string;
  icon: React.ReactNode;
  warn?: boolean;
}) {
  return (
    <article className={"metric " + (warn ? "warn" : "")}>
      <div>
        <span>{title}</span>
        <span className="metric-icon">{icon}</span>
      </div>
      <strong>
        {value}
        <em>{unit}</em>
      </strong>
      <small>{detail}</small>
    </article>
  );
}
function FormModal({
  form,
  error,
  busy,
  close,
  submit,
}: {
  form: Form;
  error: string;
  busy: boolean;
  close: () => void;
  submit: (v: Row) => void;
}) {
  const [values, setValues] = useState<Row>(() =>
    Object.fromEntries(form.fields.map((f) => [f.name, f.value ?? ""])),
  );
  return (
    <div
      className="modal-backdrop"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget && !busy) close();
      }}
    >
      <form
        className="modal"
        onSubmit={(e) => {
          e.preventDefault();
          submit(values);
        }}
      >
        <div className="modal-head">
          <div>
            <h2>{form.title}</h2>
            {form.description && <p>{form.description}</p>}
          </div>
          <button type="button" aria-label="닫기" disabled={busy} onClick={close}>
            <X size={20} />
          </button>
        </div>
        {error && (
          <div className="error-banner" role="alert">
            {error}
          </div>
        )}
        {form.preview && <div className="modal-preview">{form.preview}</div>}
        <div className="form-fields">
          {form.fields.map((f) => (
            <label key={f.name}>
              {f.label}
              {f.options ? (
                <select
                  value={values[f.name]}
                  onChange={(e) => setValues({ ...values, [f.name]: e.target.value })}
                  required
                >
                  {f.options.map((o) => (
                    <option value={o.value} key={o.value}>
                      {o.label}
                    </option>
                  ))}
                </select>
              ) : f.type === "textarea" ? (
                <textarea
                  required
                  rows={3}
                  maxLength={2000}
                  value={values[f.name]}
                  onChange={(e) => setValues({ ...values, [f.name]: e.target.value })}
                />
              ) : (
                <input
                  type={f.type || "text"}
                  required
                  min={f.min}
                  step={f.step || "1"}
                  maxLength={500}
                  value={values[f.name]}
                  onChange={(e) => setValues({ ...values, [f.name]: e.target.value })}
                />
              )}
            </label>
          ))}
        </div>
        <div className="modal-footer">
          <button type="button" disabled={busy} onClick={close}>
            취소
          </button>
          <button className="primary" disabled={busy}>
            {busy ? "처리 중…" : form.label || "기록 저장"}
            <ArrowRight size={15} />
          </button>
        </div>
      </form>
    </div>
  );
}

createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);
