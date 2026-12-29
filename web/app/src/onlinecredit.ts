import { esc } from './html';
import { t } from './i18n';

/** The line under online results, as HTML (the app's OnlineCredit): whose data they are, and „Quellen ↗“ – the search service's own page
 *  that names every source; the planner's host knows which service that is (web/host/src/search.js). */
export const onlineCredit = () => `${esc(t('web_search_online_credit'))} · <a class="sourcelink" href="${
  esc(new URL('search/v1/sources', document.baseURI).href)}" target="_blank" rel="noopener">${esc(t('search_sources'))}&nbsp;↗</a>`;
