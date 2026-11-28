const AGENTS = [
  { id: "fit", name: "مساعد قياس وملاءمة اللباس", instruction: "اختص حصراً بقياس الجسم واللباس وتقدير المقاس والاتساع والشد. افصل القياسات الفعلية عن التقديرات البصرية، ولا تغيّر شكل الجسم. اقترح تعديلات على قطع اللباس والبطانة المدمجة لتجنب المظهر السميك." },
  { id: "fabric", name: "مساعد القماش والبطانة", instruction: "اختص حصراً بمحاكاة القماش والشفافية والخامات والبطانة الداخلية المدمجة في نمط اللباس. صمم طبقات نسيجية واقعية ورقيقة ومناسبة للحركة، مع بقاء حدود التغطية اللازمة ثابتة. لا تقترح تعرية أو كشف مناطق حساسة." },
  { id: "motion", name: "مساعد الحركة والتتبع", instruction: "اختص حصراً بتتبع وضعية الجسم وثبات اللباس ثلاثي الأبعاد أثناء المشي والدوران والانحناء ورفع الذراعين. عالج الاهتزاز والانسداد وفقدان المفاصل دون إبقاء القالب عالقاً بعد فقدان التتبع." },
  { id: "quality", name: "مساعد الاختبار والجودة", instruction: "اختص حصراً باختبارات تجربة الملابس: توافق المقاسات، عدم انفصال اللباس عن الجسم، عدم ظهور فجوات أو طبقات تغطية ضخمة، الأداء على الهاتف، الخصوصية، واحترام قيود Android. لا تصف ميزة بأنها ناجحة قبل اختبارها." }
];

async function runAgent(agent, context, askAI, memory) {
  const prior = memory && memory.lastVerified ? "آخر نتيجة مثبتة:\n" + memory.lastVerified.content : "لا توجد نتيجة مثبتة سابقة.";
  return {
    id: agent.id,
    name: agent.name,
    result: await askAI([
      { role: "system", content: "أنت مساعد متخصص حصراً في ميزة تجربة الملابس الافتراضية داخل VIP X. لا تجب عن مهام عامة ولا توسع نطاق التطبيق. افصل القياسات الفعلية عن التقديرات، ولا تخترع نتائج أو قدرات غير متاحة. " + agent.instruction },
      { role: "user", content: context + "\n\n" + prior }
    ])
  };
}

async function runVipTeam(input, askAI, memoryStore) {
  const context = [
    "المهمة: " + input.goal,
    "التطبيق أو المجال: " + (input.appName || "غير محدد"),
    "معرّف الحزمة إن وجد: " + (input.packageName || "غير متوفر"),
    "السياق والأدلة المتاحة: " + (input.evidence || "لا توجد أدلة إضافية"),
    "القدرات والأدوات المتاحة: " + (input.capabilities || "المحادثة والتحليل وتكاملات النظام المصرح بها"),
    "القيود والتفضيلات: " + (input.constraints || "احرص على أفضل نتيجة عملية")
  ].join("\n");
  // Persistent memory is optional: the team must still work without a database.
  const memories = await Promise.all(AGENTS.map(async a => {
    try { return memoryStore?.getAgentMemory ? await memoryStore.getAgentMemory(a.id) : null; }
    catch { return null; }
  }));
  const reports = await Promise.all(AGENTS.map(async (a, i) => {
    try { return await runAgent(a, context, askAI, memories[i]); }
    catch (error) {
      return { id: a.id, name: a.name, result: "تعذر تشغيل هذا المحلل: " + String(error.message || "خطأ غير معروف").slice(0, 180), status: "failed" };
    }
  }));
  const memoryWrites = await Promise.all(reports.map(async r => {
    try {
      if (r.status === "failed" || !memoryStore?.saveCandidate) return false;
      await memoryStore.saveCandidate(r.id, r.result, {
        appName: input.appName || "general",
        packageName: input.packageName || "general",
        source: "vip-team"
      });
      return true;
    } catch { return false; }
  }));
  let decision;
  try {
    decision = await askAI([
      { role: "system", content: "أنت منسق فريق تجربة الملابس الافتراضية في VIP X فقط. اجمع تقارير القياس والقماش والحركة والجودة في توصية هندسية واحدة قابلة للاختبار. لا تضف وظائف عامة ولا تتجاوز قيود Android أو الخصوصية. ميّز التنفيذ الفعلي عن المقترحات ولا تدّع اختباراً لم يحدث." },
      { role: "user", content: context + "\n\n" + reports.map(r => r.name + ":\n" + r.result).join("\n\n") }
    ]);
  } catch (error) {
    const usable = reports.filter(r => r.status !== "failed");
    decision = usable.length
      ? "تعذر تشغيل المنسّق بسبب اتصال أو حصة المزود، لكن هذه تقارير الفريق المتاحة ويمكن الاستفادة منها دون فقدها.\n" + usable.map(r => "• " + r.name + ": " + r.result.slice(0, 700)).join("\n")
      : "تعذر تشغيل الفريق بسبب عدم توفر مزود ذكاء اصطناعي. لم يتم تنفيذ أي إجراء.";
  }
  return { team: reports, decision, memoryStatus: memoryWrites.every(Boolean) ? "saved" : "unavailable_or_partial" };
}
module.exports = { AGENTS, runVipTeam };
