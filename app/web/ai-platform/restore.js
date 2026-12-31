// Only restore the exported tab list once on a fresh site. Do not import any sessions.
try {
  const key = 'ai_tabs_v1', flag = 'platform.export.1231.tabs'
  if (!localStorage.getItem(flag)) {
    if (localStorage.getItem(key) === null) localStorage.setItem(key, JSON.stringify({"user": "admin", "paths": ["/ontology", "/agent/skills/poc", "/agent/workbench", "/eval", "/observe", "/workflow", "/tool", "/agent", "/knowledge", "/system/ai", "/overview", "/ontology/domains"]}))
    localStorage.setItem(flag, 'done')
  }
} catch (e) { console.warn('Browser storage is unavailable',e) }
