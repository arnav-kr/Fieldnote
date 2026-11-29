(() => {
  if (location.origin !== "https://myactivity.google.com") return []; const rows = [];
  for (const stamp of document.querySelectorAll('time[datetime], [data-timestamp]')) {
    const card = stamp.closest('[role="listitem"], article, li, [data-activity-id]');
    if (!card) continue;
    const raw = stamp.getAttribute('datetime') || stamp.dataset.timestamp;
    let date;
    if (/^\d{16}$/.test(raw)) date = new Date(Number(raw) / 1000);
    else if (/^\d{13}$/.test(raw)) date = new Date(Number(raw));
    else if (/^\d{10}$/.test(raw)) date = new Date(Number(raw) * 1000);
    else if (/^\d{4}-\d{2}-\d{2}T/.test(raw)) date = new Date(raw);
    if (!date || isNaN(date)) continue;
    const title = card.querySelector('h2,h3,[role="heading"],a')?.innerText?.trim();
    if (title) rows.push({time:date.toISOString(), title, header:'Google My Activity'});
  }
  // Some versions render dates as headings and times as plain English text.
  let day = null;
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const value = node.textContent.trim();
    if (!value || !node.parentElement?.getClientRects().length) continue;
    if (/^(Today|Yesterday)$/i.test(value)) {
      day = new Date();
      if (/Yesterday/i.test(value)) day.setDate(day.getDate() - 1);
      continue;
    }
    if (/^(?:[A-Za-z]+, )?[A-Za-z]+ \d{1,2}, \d{4}$/.test(value)) {
      const candidate = new Date(value);
      day = isNaN(candidate) ? null : candidate;
      continue;
    }
    const time = value.match(/^(\d{1,2}):(\d{2})\s*([AP]M)(?:\s*[·•].*)?$/i);
    if (!day || !time || +time[1] > 12 || +time[2] > 59) continue;
    let parent = node.parentElement, title;
    for (let depth = 0; parent && depth < 5; depth++, parent = parent.parentElement) {
      const lines = parent.innerText.split(/\n/).map(x => x.trim()).filter(Boolean);
      const detailButtons=parent.querySelectorAll('[aria-label^="Open details of activity"]');
      if(detailButtons.length===1){
        title=detailButtons[0].getAttribute('aria-label').replace(/^Open details of activity\s*/i,'').replace(/^["“]|["”]$/g,'').trim();
        if(title)break;
      }
      if (detailButtons.length>1 || lines.length > 12) break;
      const labels = [...parent.querySelectorAll('a,h2,h3,[role="heading"]')].map(x => x.innerText.trim());
      title = [...labels, ...lines].find(x => /^(Viewed|Visited|Used|Searched for|Watched|Opened|Played)\s/i.test(x));
      if (title) break;
    }
    if (!title) continue;
    const at = new Date(day);
    at.setHours(+time[1] % 12 + (/pm/i.test(time[3]) ? 12 : 0), +time[2], 0, 0);
    rows.push({time: at.toISOString(), title, header: 'Google My Activity'});
  }
  return [...new Map(rows.map(row => [row.time+"|"+row.title, row])).values()];
})()
