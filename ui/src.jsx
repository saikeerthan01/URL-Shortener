import React, { useState as state, useEffect } from "react";
import { createRoot } from "react-dom/client";
import { QRCodeSVG } from "qrcode.react";
import {
  Link2,
  ArrowRight,
  Copy,
  ChartNoAxesColumn,
  LogOut,
  QrCode,
  Pencil,
  Trash2,
  X,
  Download,
  MousePointerClick,
} from "lucide-react";
import "./style.css";
const url = (c) => location.origin + "/s/" + c,
  day = 86400000;
async function api(path, method = "GET", body) {
  const r = await fetch("/api/" + path, {
    method,
    headers: {
      "Content-Type": "application/json",
      ...(sessionStorage.token
        ? { Authorization: "Bearer " + sessionStorage.token }
        : {}),
    },
    body: body && JSON.stringify(body),
  });
  const v = await r.json().catch(() => ({}));
  if (r.status === 401 && sessionStorage.token) {
    logout();
    return;
  }
  if (!r.ok) throw Error(v.error || "Request failed (" + r.status + ")");
  return v;
}
function logout() {
  sessionStorage.removeItem("token");
  sessionStorage.removeItem("email");
  location.reload();
}
function Brand() {
  return (
    <strong className="flex items-center gap-2 text-xl tracking-tight">
      <b className="logo">
        <Link2 />
      </b>
      URL Shortener
    </strong>
  );
}
function Login() {
  const [reg, set] = state(false),
    [err, show] = state("");
  async function submit(e) {
    e.preventDefault();
    try {
      const a = await api(
        reg ? "register" : "login",
        "POST",
        Object.fromEntries(new FormData(e.target)),
      );
      sessionStorage.token = a.token;
      sessionStorage.email = a.email;
      location.reload();
    } catch (x) {
      show(x.message);
    }
  }
  return (
    <main className="login">
      <Brand />
      <div className="hero">
        <section>
          <small>LINK MANAGEMENT</small>
          <h1>
            Shorter links.
            <br />
            <em>Clearer insights.</em>
          </h1>
          <p>
            Create a memorable link, share it with a QR code and see where your
            clicks come from.
          </p>
          <div className="sample">
            <Link2 /> /s/my-project <ArrowRight /> <ChartNoAxesColumn /> Click
            analytics
          </div>
        </section>
        <form className="card grid gap-5" onSubmit={submit}>
          <h2>{reg ? "Create your account" : "Welcome back"}</h2>
          <label>
            Email address
            <input
              name="email"
              required
              type="email"
              placeholder="you@example.com"
            />
          </label>
          <label>
            Password
            <input
              name="password"
              required
              minLength="8"
              type="password"
              placeholder="At least 8 characters"
            />
          </label>
          {err && <output>{err}</output>}
          <button className="primary">
            {reg ? "Create account" : "Sign in"}
            <ArrowRight />
          </button>
          <button
            type="button"
            onClick={() => {
              set(!reg);
              show("");
            }}
          >
            {reg ? "Already registered? Sign in" : "New here? Create account"}
          </button>
        </form>
      </div>
    </main>
  );
}
function Stats({ code }) {
  const [days, range] = state(7),
    [v, set] = state(null);
  useEffect(() => {
    let alive = true;
    set(null);
    api("links/" + code + "/stats?days=" + days)
      .then((x) => alive && set(x))
      .catch((e) => alive && set({ error: e.message }));
    return () => {
      alive = false;
    };
  }, [days, code]);
  const series = Array.from({ length: days }, (_, i) => {
    const d = Math.floor(Date.now() / day) - days + i + 1;
    return {
      label: new Date(d * day).toISOString().slice(0, 10),
      hits: v?.daily?.find((x) => Number(x.label) === d)?.hits || 0,
    };
  });
  function csv() {
    const rows = [
      ["Group", "Label", "Clicks"],
      ...["daily", "source", "browser", "country", "device"].flatMap((g) =>
        (g === "daily" ? series : v[g]).map((x) => [g, x.label, x.hits]),
      ),
    ];
    const a = document.createElement("a");
    a.href = URL.createObjectURL(
      new Blob(
        [
          rows
            .map((r) =>
              r
                .map(
                  (x) =>
                    '"' +
                    String(x)
                      .replace(/^[=+@-]/, "'$&")
                      .replaceAll('"', '""') +
                    '"',
                )
                .join(","),
            )
            .join("\r\n"),
        ],
        { type: "text/csv" },
      ),
    );
    a.download = code + ".csv";
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 1000);
  }
  return (
    <>
      <div className="row">
        <h2>Click analytics</h2>
        <select value={days} onChange={(e) => range(+e.target.value)}>
          {[1, 7, 30, 90].map((x) => (
            <option key={x} value={x}>
              {x} days
            </option>
          ))}
        </select>
      </div>
      {!v
        ? "Loading…"
        : v.error || (
            <>
              <div className="row">
                <strong>
                  {v.total} clicks · {v.visitors} estimated visitors
                </strong>
                <button onClick={csv}>
                  <Download /> CSV
                </button>
              </div>
              <div className="chart">
                {series.map((x) => (
                  <div
                    key={x.label}
                    title={x.label + " • " + x.hits}
                    style={{
                      height:
                        Math.max(
                          2,
                          (x.hits * 100) /
                            Math.max(1, ...series.map((x) => x.hits)),
                        ) + "%",
                    }}
                  />
                ))}
              </div>
              <p className="row">
                <span>{series[0].label}</span>UTC
                <span>{series.at(-1).label}</span>
              </p>
              <div className="grid grid-cols-2 gap-5">
                {["browser", "device", "source", "country"].map((g) => (
                  <section key={g}>
                    <strong className="capitalize">{g}</strong>
                    {v[g].length ? (
                      v[g].map((x) => (
                        <p className="row" key={x.label}>
                          <span className="truncate">{x.label}</span>
                          {x.hits}
                        </p>
                      ))
                    ) : (
                      <p>No visits yet</p>
                    )}
                  </section>
                ))}
              </div>
            </>
          )}
    </>
  );
}
function App() {
  const [links, set] = state([]),
    [err, show] = state(""),
    [modal, open] = state(null),
    [search, find] = state(""),
    [bulk, toggle] = state(false),
    [busy, wait] = state(false);
  const reload = () =>
    api("links")
      .then(set)
      .catch((x) => show(x.message));
  useEffect(() => {
    reload();
  }, []);
  const total = links.reduce((n, x) => n + x.clicks, 0),
    top = [...links].sort((a, b) => b.clicks - a.clicks)[0];
  async function submit(e) {
    e.preventDefault();
    const f = e.currentTarget,
      d = Object.fromEntries(new FormData(f)),
      edit = modal?.edit;
    wait(true);
    show("");
    try {
      const items =
        bulk && !edit
          ? d.destination.split(/\r?\n/).filter((x) => x.trim())
          : [d.destination];
      if (!items.length || items.length > 25) throw Error("Enter 1 to 25 URLs");
      const failed = [];
      for (let destination of items)
        try {
          await api(
            "links" + (edit ? "/" + edit.code : ""),
            edit ? "PUT" : "POST",
            {
              ...d,
              destination: destination.trim(),
              expires: d.expires ? new Date(d.expires).getTime() : null,
              enabled: !!d.enabled,
            },
          );
        } catch (x) {
          failed.push(destination + " — " + x.message);
        }
      if (failed.length) show(failed.join(" · "));
      else {
        f.reset();
        open(null);
        show(edit ? "Changes saved" : "Your links are ready");
      }
      await reload();
    } finally {
      wait(false);
    }
  }
  async function copy(c) {
    try {
      await navigator.clipboard.writeText(url(c));
      show("Copied " + url(c));
    } catch {
      prompt("Copy link", url(c));
    }
  }
  const edit = modal?.edit;
  const exp = (x) =>
    x
      ? new Date(x - new Date(x).getTimezoneOffset() * 60000)
          .toISOString()
          .slice(0, 16)
      : "";
  return (
    <>
      <header>
        <nav className="row">
          <Brand />
          <div className="flex items-center gap-2">
            <span className="hidden sm:block">{sessionStorage.email}</span>
            <button title="Sign out" onClick={logout}>
              <LogOut />
            </button>
          </div>
        </nav>
      </header>
      <main>
        <small>WORKSPACE</small>
        <h1>Link dashboard</h1>
        <div className="grid sm:grid-cols-3 gap-4 mb-6">
          {[
            ["Total links", links.length, Link2],
            ["Total clicks", total, MousePointerClick],
            ["Most clicked", total ? "/" + top.code : "—", ChartNoAxesColumn],
          ].map(([label, value, Icon]) => (
            <div className="metric" key={label}>
              <b className="logo">
                <Icon />
              </b>
              <div className="min-w-0">
                <p>{label}</p>
                <h2 className="truncate">{value}</h2>
              </div>
            </div>
          ))}
        </div>
        <form className="card grid gap-4" onSubmit={submit}>
          <div className="row">
            <h2>Create a short link</h2>
            <button type="button" onClick={() => toggle(!bulk)}>
              {bulk ? "Single URL" : "Bulk create"}
            </button>
          </div>
          <div className="flex gap-3 flex-wrap">
            {bulk ? (
              <textarea
                name="destination"
                required
                placeholder="One URL per line, up to 25"
              />
            ) : (
              <input
                type="url"
                required
                name="destination"
                placeholder="Paste a long URL starting with https://"
              />
            )}
            <button disabled={busy} className="primary">
              Shorten <ArrowRight />
            </button>
          </div>
          {!bulk && (
            <details>
              <summary>Custom alias, expiration & password</summary>
              <div className="grid md:grid-cols-3 gap-4 mt-4">
                <label>
                  Custom alias
                  <input name="alias" placeholder="my-project" />
                </label>
                <label>
                  Expires locally at
                  <input type="datetime-local" name="expires" />
                </label>
                <label>
                  Link password
                  <input
                    type="password"
                    name="password"
                    autoComplete="new-password"
                    placeholder="Optional"
                  />
                </label>
              </div>
            </details>
          )}
        </form>
        {err && !modal && <output role="status">{err}</output>}
        <div className="row mt-9 mb-4 flex-wrap">
          <h2>Your links</h2>
          <div className="flex gap-2">
            <input
              placeholder="Search links"
              onChange={(e) => find(e.target.value.toLowerCase())}
            />
            <button onClick={reload}>Refresh</button>
          </div>
        </div>
        <article>
          {!links.length && (
            <p className="p-7">Create your first short link above.</p>
          )}
          {links
            .filter((x) =>
              (x.code + x.destination).toLowerCase().includes(search),
            )
            .map((x) => (
              <div className="item" key={x.code}>
                <div className="min-w-0 flex-1">
                  <a href={url(x.code)} target="_blank" rel="noreferrer">
                    /s/{x.code} ↗
                  </a>{" "}
                  <small>
                    {!x.enabled
                      ? "Disabled"
                      : x.expires && x.expires < Date.now()
                        ? "Expired"
                        : x.locked
                          ? "Protected"
                          : "Active"}
                  </small>
                  <p className="truncate">{x.destination}</p>
                </div>
                <div className="flex items-center flex-wrap">
                  <button
                    title="Analytics"
                    onClick={() => open({ stats: x.code })}
                  >
                    <ChartNoAxesColumn />
                    {x.clicks}
                  </button>
                  <button title="Copy" onClick={() => copy(x.code)}>
                    <Copy />
                  </button>
                  <button title="QR code" onClick={() => open({ qr: x.code })}>
                    <QrCode />
                  </button>
                  <button
                    title="Edit"
                    onClick={() => {
                      show("");
                      open({ edit: x });
                    }}
                  >
                    <Pencil />
                  </button>
                  <button
                    title="Delete"
                    onClick={async () => {
                      if (confirm("Delete this link and its analytics?"))
                        try {
                          await api("links/" + x.code, "DELETE");
                          reload();
                        } catch (e) {
                          show(e.message);
                        }
                    }}
                  >
                    <Trash2 />
                  </button>
                </div>
              </div>
            ))}
        </article>
        {modal && (
          <div className="overlay">
            <section className="card grid gap-5" role="dialog">
              <div className="row">
                <strong>/s/{modal.qr || modal.stats || edit?.code}</strong>
                <button onClick={() => open(null)}>
                  <X />
                </button>
              </div>
              {modal.stats && <Stats code={modal.stats} />}
              {modal.qr && (
                <>
                  <QRCodeSVG
                    className="mx-auto"
                    size={220}
                    marginSize={4}
                    value={url(modal.qr)}
                  />
                  <button
                    className="primary"
                    onClick={() => {
                      const a = document.createElement("a");
                      a.href =
                        "data:image/svg+xml;charset=utf-8," +
                        encodeURIComponent(
                          new XMLSerializer().serializeToString(
                            document.querySelector('.overlay svg[width="220"]'),
                          ),
                        );
                      a.download = modal.qr + ".svg";
                      a.click();
                    }}
                  >
                    Save QR code
                  </button>
                </>
              )}
              {edit && (
                <form onSubmit={submit} className="grid gap-5">
                  <label>
                    Destination
                    <input
                      type="url"
                      required
                      name="destination"
                      defaultValue={edit.destination}
                    />
                  </label>
                  <label>
                    Expiration
                    <input
                      type="datetime-local"
                      name="expires"
                      defaultValue={exp(edit.expires)}
                    />
                  </label>
                  <label>
                    <input
                      type="checkbox"
                      name="enabled"
                      defaultChecked={edit.enabled}
                    />{" "}
                    Enabled
                  </label>
                  <button disabled={busy} className="primary">
                    Save changes
                  </button>
                  {err && <output>{err}</output>}
                </form>
              )}
            </section>
          </div>
        )}
      </main>
    </>
  );
}
createRoot(document.querySelector("#root")).render(
  sessionStorage.token ? <App /> : <Login />,
);
