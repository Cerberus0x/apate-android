import { useEffect, useMemo, useRef, useState } from "react";
import { CheckIcon, DownloadIcon, FileIcon, ReloadIcon } from "@radix-ui/react-icons";
import "@fontsource/outfit/500.css";
import "@fontsource/outfit/900.css";
import "@fontsource/noto-sans-sc/400.css";
import "@fontsource/noto-sans-sc/600.css";
import { MobileScroll } from "./mobile";

type Mode = "disguise" | "reveal";
type Format = "auto" | "jpg" | "mp4" | "mov" | "exe" | "custom";
type OutputMode = "in-place" | "save-as";
type OperationState = "idle" | "processing" | "success";

const formats: Array<{ id: Format; label: string }> = [
  { id: "auto", label: "一键伪装" },
  { id: "jpg", label: "JPG" },
  { id: "mp4", label: "MP4" },
  { id: "mov", label: "MOV" },
  { id: "exe", label: "EXE" },
  { id: "custom", label: "自定义" },
];

export default function Prototype() {
  const [mode, setMode] = useState<Mode>("disguise");
  const [format, setFormat] = useState<Format>("auto");
  const [output, setOutput] = useState<OutputMode>("in-place");
  const [operation, setOperation] = useState<OperationState>("idle");
  const timer = useRef<number | null>(null);

  useEffect(() => () => {
    if (timer.current !== null) window.clearTimeout(timer.current);
  }, []);

  const copy = useMemo(() => mode === "reveal" ? {
    file: "vacation.mp4.jpg",
    detail: "1.8 GB · Download",
    section: "还原方式",
    hint: "自动识别 Windows Apate v1.4.x 恢复数据",
    action: "开始还原",
    working: "正在还原",
    done: "文件已成功还原",
  } : {
    file: "vacation.mp4",
    detail: "1.8 GB · Download",
    section: "伪装方式",
    hint: "只修改必要字节，大文件也可快速完成",
    action: "开始伪装",
    working: "正在伪装",
    done: "文件已成功伪装",
  }, [mode]);

  function changeMode(next: Mode) {
    setMode(next);
    setOperation("idle");
  }

  function runOperation() {
    if (operation === "processing") return;
    if (operation === "success") {
      setOperation("idle");
      return;
    }
    setOperation("processing");
    timer.current = window.setTimeout(() => setOperation("success"), 1400);
  }

  return (
    <MobileScroll className="app-screen">
      <main className="apate-screen" aria-label="Apate Android 文件伪装器">
        <div className="ambient ambient-one" aria-hidden="true" />
        <div className="ambient ambient-two" aria-hidden="true" />

        <header className="app-header">
          <div>
            <h1>Apate</h1>
            <p>兼容 Windows Apate v1.4.x</p>
          </div>
          <div className="mode-switch" role="tablist" aria-label="操作模式">
            <button className={mode === "disguise" ? "active" : ""} role="tab" aria-selected={mode === "disguise"} onClick={() => changeMode("disguise")}>伪装</button>
            <button className={mode === "reveal" ? "active" : ""} role="tab" aria-selected={mode === "reveal"} onClick={() => changeMode("reveal")}>还原</button>
          </div>
        </header>

        <section className="file-hero" aria-label="已选择文件">
          <div className="hero-art">
            <img src="/assets/apate/hero-transparent.png" alt="蓝色玻璃文件图标" draggable={false} />
          </div>
          <div className="file-copy">
            <h2>{copy.file}</h2>
            <p>{copy.detail}</p>
            <div className="file-action-row">
              <span>{output === "in-place" ? "支持快速原地处理" : "创建新的输出文件"}</span>
              <button className="replace-button"><ReloadIcon />更换</button>
            </div>
          </div>
        </section>

        <section className="format-section">
          <div className="section-heading">
            <h3>{copy.section}</h3>
            <span>{mode === "reveal" ? "自动识别" : "选择目标外观"}</span>
          </div>
          <div className="format-grid" role="radiogroup" aria-label={copy.section}>
            {formats.map((item) => {
              const selected = format === item.id;
              return (
                <button key={item.id} className={`format-option ${selected ? "selected" : ""}`} role="radio" aria-checked={selected} onClick={() => setFormat(item.id)}>
                  <span className="format-ring">{selected ? <CheckIcon /> : <span />}</span>
                  <span>{mode === "reveal" && item.id === "auto" ? "自动识别" : item.label}</span>
                </button>
              );
            })}
          </div>
        </section>

        <section className="output-panel">
          <div className="panel-title">
            <h3>输出位置</h3>
            <FileIcon aria-hidden="true" />
          </div>
          <div className="output-switch" role="radiogroup" aria-label="输出位置">
            <button className={output === "in-place" ? "active" : ""} role="radio" aria-checked={output === "in-place"} onClick={() => setOutput("in-place")}>
              <span className="choice-icon"><CheckIcon /></span>原地处理
            </button>
            <button className={output === "save-as" ? "active" : ""} role="radio" aria-checked={output === "save-as"} onClick={() => setOutput("save-as")}>
              <span className="choice-icon"><DownloadIcon /></span>另存为
            </button>
          </div>
          <p className="safety-hint"><span aria-hidden="true" />{copy.hint}</p>
          <div className="panel-divider" />
          <button className={`primary-cta ${operation}`} onClick={runOperation} aria-live="polite">
            {operation === "processing" && <span className="spinner" aria-hidden="true" />}
            {operation === "success" && <CheckIcon aria-hidden="true" />}
            {operation === "idle" ? copy.action : operation === "processing" ? copy.working : copy.done}
          </button>
          {operation === "success" && <p className="success-detail">已验证恢复信息，可与 Windows 版本双向互通</p>}
        </section>

        <footer>APATE ANDROID · COMPATIBILITY FIRST</footer>
      </main>
    </MobileScroll>
  );
}
