(function () {
  "use strict";

  const EXAMPLES = {
    "Factual QA": "What is the difference between REST and SOAP?",
    "Analytical explanation": "Explain how HTTP status codes work.",
    "Instruction following": "List advantages of REST using 5 bullet points.",
    "Comparative reasoning": "Compare REST and GraphQL scalability.",
    "Coding": "Write a Java method that checks whether a string is a palindrome.",
    "Other": "How should I prepare for a software engineering job interview?"
  };
  const CHOICES = [
    ["A_BETTER", "A is better"],
    ["B_BETTER", "B is better"],
    ["BOTH_GOOD", "Both equally good"],
    ["BOTH_BAD", "Both are poor"]
  ];

  const $ = (id) => document.getElementById(id);
  const store = {
    get(k) { try { return localStorage.getItem(k); } catch (e) { return null; } },
    set(k, v) { try { localStorage.setItem(k, v); } catch (e) { /* storage unavailable */ } },
    del(k) { try { localStorage.removeItem(k); } catch (e) { /* storage unavailable */ } }
  };

  let study = null;
  let participantId = store.get("participantId");
  let resumeCode = null;
  let category = null;
  let trial = null;
  let pending = null; // { text, contextToken, options, requiredIndex, seededPromptId }
  let seededTask = null;

  function show(view) {
    document.querySelectorAll("main > section").forEach(s => s.classList.add("hidden"));
    $("view-" + view).classList.remove("hidden");
    window.scrollTo(0, 0);
  }

  async function api(method, url, body) {
    const res = await fetch(url, {
      method,
      headers: body ? { "Content-Type": "application/json" } : {},
      body: body ? JSON.stringify(body) : undefined
    });
    let data = null;
    try { data = await res.json(); } catch (e) { /* empty body */ }
    if (!res.ok) {
      const err = new Error((data && (data.detail || data.title)) || ("Request failed (" + res.status + ")"));
      err.status = res.status;
      throw err;
    }
    return data;
  }

  function setProgress(pv) {
    const p = $("progress");
    let html = "";
    if (pv.seededTotal > 0) {
      html += "Fixed questions <strong>" + pv.seededDone + "</strong> of " + pv.seededTotal + " &nbsp;|&nbsp; ";
    }
    html += "Your questions <strong>" + pv.trialsStarted + "</strong> of up to " + pv.maxTrials;
    p.innerHTML = html;
    p.classList.remove("hidden");
  }

  // ── Resume code: progress lives on the server, so the participant can come back
  //    after closing the browser, on another device, or in a browser without local storage.
  function personalLink() {
    return location.origin + location.pathname + "?r=" + encodeURIComponent(resumeCode);
  }

  function setParticipant(pv) {
    participantId = pv.participantId;
    store.set("participantId", participantId);
    if (pv.resumeCode) {
      resumeCode = pv.resumeCode;
      store.set("resumeCode", resumeCode);
      $("resume-code-shown").textContent = resumeCode;
      $("resume-banner").classList.remove("hidden");
      // Keep the code in the address bar so a bookmark or reload continues the study.
      try { history.replaceState(null, "", "?r=" + encodeURIComponent(resumeCode)); } catch (e) { /* ignore */ }
    }
    setProgress(pv);
  }

  function forgetParticipant() {
    store.del("participantId");
    store.del("resumeCode");
    participantId = null;
    resumeCode = null;
    $("resume-banner").classList.add("hidden");
    try { history.replaceState(null, "", location.pathname); } catch (e) { /* ignore */ }
  }

  // Copies the resume code (or the personal link) to the clipboard. Where the browser blocks the
  // clipboard, the button says so instead of showing other text in its place.
  async function copyToClipboard(btnId, text, label, done) {
    const btn = $(btnId);
    let ok = false;
    try {
      await navigator.clipboard.writeText(text);
      ok = true;
    } catch (e) {
      // Older or in-app browsers: fall back to a hidden text field.
      const ta = document.createElement("textarea");
      ta.value = text;
      ta.setAttribute("readonly", "");
      ta.style.position = "fixed";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      ta.select();
      try { ok = document.execCommand("copy"); } catch (e2) { ok = false; }
      document.body.removeChild(ta);
    }
    btn.textContent = ok ? done : "Couldn't copy, please write it down";
    setTimeout(() => { btn.textContent = label; }, 3000);
  }

  $("copy-code").addEventListener("click", () => copyToClipboard("copy-code", resumeCode, "Copy code", "Code copied"));
  $("copy-link").addEventListener("click", () => copyToClipboard("copy-link", personalLink(), "Copy link", "Link copied"));

  async function resumeWith(code) {
    const pv = await api("POST", "/api/participants/resume", { code });
    setParticipant(pv);
    await nextTask();
  }

  $("resume-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    $("resume-error").textContent = "";
    const code = $("resume-code").value.trim();
    if (!code) { $("resume-error").textContent = "Enter your code."; return; }
    try { await resumeWith(code); } catch (err) { $("resume-error").textContent = err.message; }
  });

  // Asks the server what comes next: unrated answers, a fixed question, the participant's own question, or the end.
  async function nextTask() {
    try {
      const n = await api("GET", "/api/participants/" + participantId + "/next");
      setProgress(n.progress);
      if (n.kind === "pending") { trial = n.pendingTrial; renderTrial(true); return; }
      if (n.kind === "seeded") { openSeeded(n.seeded); return; }
      if (n.kind === "own") { seededTask = null; openPrompt(); return; }
      $("done-text").textContent = "You have answered all the questions in this study. Thank you for taking part!";
      $("again").classList.add("hidden");
      show("done");
    } catch (err) {
      if (err.status === 404) { forgetParticipant(); show("consent"); return; }
      $("fatal-text").textContent = err.message;
      show("error");
    }
  }

  function openSeeded(task) {
    seededTask = task;
    $("seeded-position").textContent = "Fixed question " + task.position + " of " + task.total;
    $("seeded-category").textContent = "Task type: " + task.category;
    $("seeded-prompt").textContent = task.prompt;
    $("seeded-error").textContent = "";
    show("seeded");
  }

  $("seeded-go").addEventListener("click", async () => {
    pending = { text: seededTask.prompt, contextToken: null, options: [], requiredIndex: null, seededPromptId: seededTask.id };
    if (!study.contextStepEnabled) { runTrial(-1); return; }
    loading("Preparing the options", "This takes a moment.");
    try {
      const r = await api("POST", "/api/trials/context-options", { participantId, seededPromptId: seededTask.id });
      pending.contextToken = r.contextToken;
      pending.options = r.options;
      pending.requiredIndex = r.requiredIndex;
      renderContext();
    } catch (err) {
      show("seeded");
      $("seeded-error").textContent = err.message;
    }
  });

  // ── Consent ─────────────────────────────────────────────
  $("consent-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    $("consent-error").textContent = "";
    if (!$("consent").checked) {
      $("consent-error").textContent = "Tick the box to confirm you agree to take part.";
      return;
    }
    if (!$("programming").value) {
      $("consent-error").textContent = "Tell us whether you have programming experience.";
      $("programming").focus();
      return;
    }
    try {
      const fam = $("familiarity").value;
      const p = await api("POST", "/api/participants", {
        consent: true,
        programmingExperience: $("programming").value,
        background: $("background").value || null,
        llmFamiliarity: fam ? Number(fam) : null,
        accessCode: $("access").value || null
      });
      setParticipant(p);
      nextTask();
    } catch (err) {
      $("consent-error").textContent = err.message;
    }
  });

  // ── Prompt ──────────────────────────────────────────────
  function openPrompt() {
    $("prompt").value = "";
    $("prompt-error").textContent = "";
    show("prompt");
    $("prompt").focus();
  }

  function renderCategories() {
    const wrap = $("categories");
    wrap.innerHTML = "";
    study.taskCategories.forEach(c => {
      const b = document.createElement("button");
      b.type = "button";
      b.className = "chip";
      b.textContent = c;
      b.setAttribute("aria-pressed", String(c === category));
      b.addEventListener("click", () => { category = c; renderCategories(); });
      wrap.appendChild(b);
    });
  }

  $("example").addEventListener("click", () => {
    const c = category || "Factual QA";
    if (!category) { category = c; renderCategories(); }
    $("prompt").value = EXAMPLES[c] || EXAMPLES["Other"];
  });

  function loading(title, text) {
    $("loading-title").textContent = title;
    $("loading-text").textContent = text;
    show("loading");
  }

  function promptError(text, message, status) {
    if (status === 404) { forgetParticipant(); }
    show("prompt");
    $("prompt").value = text;
    $("prompt-error").textContent = message;
  }

  $("prompt-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const text = $("prompt").value.trim();
    $("prompt-error").textContent = "";
    if (!category) { $("prompt-error").textContent = "Choose the type of task first."; return; }
    if (!text) { $("prompt-error").textContent = "Type a question to continue."; return; }
    pending = { text, contextToken: null, options: [], requiredIndex: null, seededPromptId: null };
    if (!study.contextStepEnabled) { runTrial(-1); return; }
    loading("Preparing a few options", "This takes a few seconds.");
    try {
      const r = await api("POST", "/api/trials/context-options", { participantId, taskCategory: category, prompt: text });
      pending.contextToken = r.contextToken;
      pending.options = r.options;
      renderContext();
    } catch (err) {
      promptError(text, err.message, err.status);
    }
  });

  function renderContext() {
    const fixed = pending.requiredIndex !== null && pending.requiredIndex !== undefined;
    $("context-question").textContent = pending.text;
    $("context-error").textContent = "";
    const note = $("context-instruction");
    $("context-intro").textContent = fixed
      ? "All answers will take this context into account."
      : "Pick the statement that best describes your situation. All answers will take it into account. If none fits, choose the last option.";
    $("context-back").textContent = fixed ? "Back" : "Edit my question";
    if (fixed) {
      note.textContent = "This is a fixed question that every participant answers with the same context. " +
        "Please keep the highlighted option: \u201c" + pending.options[pending.requiredIndex] + "\u201d";
      note.classList.remove("hidden");
    } else {
      note.classList.add("hidden");
    }
    const wrap = $("context-options");
    wrap.innerHTML = "";
    let opts = pending.options.map((o, i) => [String(i), o, ""]);
    if (!fixed) opts = opts.concat([["-1", "None of these, just answer my question.", "none"]]);
    opts.forEach(([val, label, cls], i) => {
      const id = "ctx-" + i;
      const input = document.createElement("input");
      input.type = "radio"; input.name = "ctx"; input.id = id; input.value = val;
      if (fixed) {
        input.checked = Number(val) === pending.requiredIndex;
        input.disabled = !input.checked;
      }
      const lab = document.createElement("label");
      lab.htmlFor = id; lab.textContent = label;
      if (cls) lab.className = cls;
      wrap.appendChild(input); wrap.appendChild(lab);
    });
    show("context");
  }

  $("context-form").addEventListener("submit", (e) => {
    e.preventDefault();
    const picked = document.querySelector('input[name="ctx"]:checked');
    if (!picked) { $("context-error").textContent = "Choose one option, or the last one to skip."; return; }
    runTrial(Number(picked.value));
  });

  $("context-options").addEventListener("change", () => { $("context-error").textContent = ""; });

  $("context-back").addEventListener("click", () => {
    if (pending.seededPromptId) { show("seeded"); return; }
    show("prompt"); $("prompt").value = pending.text;
  });

  async function runTrial(selectedIndex) {
    loading("Collecting six answers", "Three models are answering in two ways each. This usually takes 15\u201360 seconds.");
    try {
      trial = await api("POST", "/api/trials", {
        participantId, taskCategory: category, prompt: pending.text,
        contextToken: pending.contextToken, selectedContextIndex: selectedIndex,
        seededPromptId: pending.seededPromptId
      });
      if (!trial.anyVotable) { show("noresult"); return; }
      renderTrial(false);
    } catch (err) {
      if (pending.seededPromptId) { show("seeded"); $("seeded-error").textContent = err.message; return; }
      promptError(pending.text, err.message, err.status);
    }
  }

  $("retry").addEventListener("click", () => {
    if (pending && pending.seededPromptId) { show("seeded"); return; }
    show("prompt"); $("prompt").value = pending ? pending.text : "";
  });

  // ── Compare & vote ──────────────────────────────────────
  function answerCard(resp, side) {
    const el = document.createElement("article");
    el.className = "answer " + side;
    const body = resp.ok
      ? '<div class="body">' + window.renderMarkdown(resp.text) + "</div>"
      : '<div class="body failed">' + window.escapeHtml(resp.text) + "</div>";
    el.innerHTML = '<header><span class="mark" aria-hidden="true">' + resp.label +
      "</span><span>Response " + resp.label + "</span></header>" + body;
    return el;
  }

  // Tick-box reasons for the chosen option, plus free text (required only for "Other").
  function renderReasons(slot, choice) {
    const box = $("reasons-" + slot);
    const opts = (study.reasonOptions && study.reasonOptions[choice]) || [];
    const title = choice === "A_BETTER" ? "Why is A better? Tick all that apply."
      : choice === "B_BETTER" ? "Why is B better? Tick all that apply."
      : choice === "BOTH_GOOD" ? "Why are they equally good? Tick all that apply."
      : "What is wrong with both? Tick all that apply.";
    box.innerHTML = '<p class="reasons-title">' + title + '</p><div class="reason-grid">' +
      opts.map((o, i) => '<label class="check"><input type="checkbox" name="tag-' + slot + '" value="' + o.code + '" id="tag-' +
        slot + "-" + i + '"> ' + window.escapeHtml(o.label) + "</label>").join("") + "</div>" +
      '<label for="reason-' + slot + '" id="reason-label-' + slot + '">Anything to add? (optional)</label>' +
      '<textarea class="reason" id="reason-' + slot + '" maxlength="5000"></textarea>';
    box.classList.remove("hidden");
    box.onchange = () => {
      const other = box.querySelector('input[value="OTHER"]');
      $("reason-label-" + slot).textContent = other && other.checked
        ? "Please describe the other reason" : "Anything to add? (optional)";
    };
  }

  function renderTrial(pendingAgain) {
    $("pending-note").classList.toggle("hidden", !pendingAgain);
    $("shown-prompt").textContent = trial.prompt;
    const sc = $("shown-context");
    if (trial.selectedContext) { sc.textContent = "Context you added: " + trial.selectedContext; sc.classList.remove("hidden"); }
    else { sc.classList.add("hidden"); }
    const wrap = $("models");
    wrap.innerHTML = "";
    trial.models.forEach(m => {
      const sec = document.createElement("section");
      sec.className = "model";
      sec.innerHTML = '<div class="model-head"><h3>' + m.modelLabel + "</h3>" +
        (m.votable ? "" : '<span class="small muted">Not rated: one answer is missing</span>') + "</div>";
      const pair = document.createElement("div");
      pair.className = "pair";
      pair.appendChild(answerCard(m.responseA, "a"));
      pair.appendChild(answerCard(m.responseB, "b"));
      sec.appendChild(pair);

      if (m.votable) {
        const v = document.createElement("div");
        v.className = "vote";
        const name = "vote-" + m.slot;
        v.innerHTML = '<fieldset><legend>Which answer from ' + m.modelLabel + " is better?</legend>" +
          '<div class="seg">' + CHOICES.map(([val, label], i) =>
            '<input type="radio" id="' + name + "-" + i + '" name="' + name + '" value="' + val + '">' +
            '<label for="' + name + "-" + i + '">' + label + "</label>").join("") + "</div></fieldset>" +
          '<div class="reasons hidden" id="reasons-' + m.slot + '"></div>';
        v.querySelectorAll('input[name="' + name + '"]').forEach(r =>
          r.addEventListener("change", () => renderReasons(m.slot, r.value)));
        sec.appendChild(v);
      }
      wrap.appendChild(sec);
    });

    const best = $("best-seg");
    best.innerHTML = "";
    const opts = trial.models.filter(m => m.votable).map(m => [String(m.slot), m.modelLabel]).concat([["0", "None of them"]]);
    opts.forEach(([val, label], i) => {
      best.insertAdjacentHTML("beforeend",
        '<input type="radio" id="best-' + i + '" name="best" value="' + val + '">' +
        '<label for="best-' + i + '">' + label + "</label>");
    });
    best.style.gridTemplateColumns = "repeat(" + Math.min(opts.length, 4) + ", 1fr)";
    $("best-reason").value = "";
    $("vote-error").textContent = "";
    $("vote-submit").disabled = false;
    show("compare");
  }

  $("vote-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const err = $("vote-error");
    err.textContent = "";
    const minReason = study.minReasonChars || 0;
    const votes = [];
    for (const m of trial.models.filter(x => x.votable)) {
      const picked = document.querySelector('input[name="vote-' + m.slot + '"]:checked');
      if (!picked) { err.textContent = "Choose an option for " + m.modelLabel + "."; return; }
      const reason = $("reason-" + m.slot).value.trim();
      const tags = Array.from(document.querySelectorAll('input[name="tag-' + m.slot + '"]:checked')).map(x => x.value);
      if (tags.length === 0 && reason.length < minReason) {
        err.textContent = "Tick at least one reason for " + m.modelLabel + ".";
        return;
      }
      if (tags.includes("OTHER") && reason.length < minReason) {
        err.textContent = "You ticked \u201cOther\u201d for " + m.modelLabel + ": please describe the reason.";
        $("reason-" + m.slot).focus();
        return;
      }
      votes.push({ slot: m.slot, choice: picked.value, reason, reasonTags: tags });
    }
    const best = document.querySelector('input[name="best"]:checked');
    if (!best) { err.textContent = "Choose the best model overall."; return; }

    $("vote-submit").disabled = true;
    try {
      const r = await api("POST", "/api/trials/" + trial.trialId + "/evaluation", {
        participantId, votes, bestSlot: Number(best.value), bestReason: $("best-reason").value.trim() || null
      });
      const pv = await api("GET", "/api/participants/" + participantId);
      setProgress(pv);
      const more = pv.trialsStarted < pv.maxTrials || pv.seededDone < pv.seededTotal;
      $("done-text").textContent = more
        ? "You have rated " + r.trialsEvaluated + " question" + (r.trialsEvaluated === 1 ? "" : "s") +
          ". Each extra question makes the results more reliable."
        : "You have answered all the questions in this study. Thank you for taking part!";
      $("again").classList.toggle("hidden", !more);
      show("done");
    } catch (ex) {
      $("vote-submit").disabled = false;
      err.textContent = ex.message;
    }
  });

  $("again").addEventListener("click", nextTask);

  // ── Boot ────────────────────────────────────────────────
  (async function init() {
    try {
      study = await api("GET", "/api/study");
      $("prompt").maxLength = study.maxPromptChars;
      if (study.accessCodeRequired) $("access-wrap").classList.remove("hidden");
      renderCategories();
      // 1) Personal link (?r=CODE): works even when this browser has no stored progress.
      const urlCode = new URLSearchParams(location.search).get("r");
      if (urlCode) {
        try {
          await resumeWith(urlCode);
          return;
        } catch (e) {
          forgetParticipant();
          $("resume-code").value = urlCode;
          $("resume-error").textContent = e.message;
          show("consent");
          return;
        }
      }
      // 2) Progress stored in this browser.
      if (participantId) {
        try {
          setParticipant(await api("GET", "/api/participants/" + participantId));
          await nextTask();
          return;
        } catch (e) {
          forgetParticipant();
        }
      }
      show("consent");
    } catch (e) {
      $("fatal-text").textContent = "The study server could not be reached. " + e.message;
      show("error");
    }
  })();
})();
