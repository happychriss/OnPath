// "Share" (the sheet's Share, My routes → ⋮ → Share plan): the plan as a QR code (the OnPath app scans it) and as a link
// – and, from the sheet, Export GPX of the shown plan ([gpx]; the sheet has no ⋯ since 2026-10-31, owner). The plan sits after "#" in
// the link, so it never reaches a server – whoever opens the link plans the same route in their browser or app.
import { floatDialog } from './floatcard';
import { esc } from './html';
import qrcode from 'qrcode-generator';
import { t } from './i18n';
import { icon } from './icons';
import { problem } from './diag';

let open: HTMLDialogElement | null = null;

/** [points] = the plan's points, [qrMax] = the engine's shareQrMax (the app's PlanLinks.QR_MAX_POINTS): above it the
 *  link alone with one fact line, no QR code (owner 2026-12-08). */
export function shareDialog(link: string, title: string | null, points: number, qrMax: number,
                            hint?: (box: HTMLElement) => void, gpx?: () => void) {
  open?.close();
  const tooMany = points > qrMax;
  const svg = tooMany ? null : qrSvg(link);
  const d = document.createElement('dialog');
  d.className = 'share mid'; // in the middle on a phone too, like My tours (Chriss 2026-12-27)
  const html = `
    <h2>${esc(t('web_share'))}</h2>
    ${svg ? `<p class="scanline">${esc(t('web_share_scan'))}</p>` : ''}
    ${svg ? `<div class="qr" role="img" aria-label="${esc(t('web_share_qr'))}">${svg}</div>` : ''}
    ${tooMany ? `<p class="qrnone">${esc(t('web_share_qr_too_many'))}</p>` : ''}
    <p class="muted">${esc(t('web_share_text'))}</p>
    <input id="shareLink" readonly aria-label="${esc(t('web_share_link'))}">
    <div class="floatrow">
      <button id="closeShare" class="out">${esc(t('common_close'))}</button>
      ${'share' in navigator ? `<button id="sysShare" class="out">${esc(t('web_share_system'))}</button>` : ''}
      <button id="copyLink" class="go">${esc(t('web_copy_link'))}</button>
    </div>
    ${gpx ? `<button id="exportGpx" class="textbtn">${icon('download', 18)}${esc(t('common_export_gpx'))}</button>` : ''}
    <div id="shareStatus" class="status muted"></div>
    <div id="shareHint"></div>`;
  document.body.append(d);
  floatDialog(d, html);
  const input = d.querySelector<HTMLInputElement>('#shareLink')!;
  input.value = link;
  const say = (t: string) => { d.querySelector('#shareStatus')!.textContent = t; };
  d.querySelector<HTMLButtonElement>('#copyLink')!.onclick = async () => {
    try { await navigator.clipboard.writeText(link); say(t('web_link_copied')); }
    catch { input.select(); say(t('web_copy_by_hand')); } // expected: clipboard blocked (frame, http)
  };
  d.querySelector<HTMLButtonElement>('#sysShare')?.addEventListener('click', () => {
    navigator.share({ title: title ?? t('web_name_share'), url: link })
      .catch(() => { /* expected: the user closed the share sheet */ });
  });
  d.querySelector<HTMLButtonElement>('#closeShare')!.onclick = () => d.close();
  d.querySelector<HTMLButtonElement>('#exportGpx')?.addEventListener('click', () => gpx?.());
  d.addEventListener('close', () => { if (open === d) open = null; });
  open = d;
  hint?.(d.querySelector<HTMLElement>('#shareHint')!); // the one calm line about the app (apphint.ts)
}

/** The link as a QR code; null when it does not fit one (a long plan): the dialog then offers the link alone, never fails. */
export function qrSvg(link: string): string | null {
  try {
    const qr = qrcode(0, 'M');
    qr.addData(link, 'Byte');
    qr.make();
    return qr.createSvgTag({ scalable: true, margin: 2 });
  } catch (e) {
    problem('share', 'The link is too long for a QR code – only the link is offered', e);
    return null;
  }
}

