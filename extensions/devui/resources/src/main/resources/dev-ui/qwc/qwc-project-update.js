import { QwcHotReloadElement, html, css } from 'qwc-hot-reload-element';
import { JsonRpc } from 'jsonrpc';
import { notifier } from 'notifier';
import '@vaadin/button';
import '@vaadin/icon';
import '@vaadin/progress-bar';
import '@vaadin/details';
import '@qomponent/qui-badge';
import { msg, str, updateWhenLocaleChanges } from 'localization';

/**
 * This component is the content of the update dialog: whether a newer Quarkus version is available for this project,
 * and lets the user preview and apply the update (the same backend as `quarkus update`).
 */
export class QwcProjectUpdate extends QwcHotReloadElement {

    jsonRpc = new JsonRpc("devui-project-update", false);

    static styles = css`
        :host {
            display: flex;
            flex-direction: column;
            gap: 1em;
            padding: 15px;
            height: 100%;
            overflow: auto;
            box-sizing: border-box;
        }
        :host > * {
            flex-shrink: 0;
        }
        .status {
            display: flex;
            align-items: center;
            gap: 1em;
            font-size: var(--lumo-font-size-l);
        }
        .status > vaadin-icon {
            width: 2em;
            height: 2em;
            flex-shrink: 0;
        }
        .check {
            margin-left: auto;
            display: flex;
            align-items: center;
            gap: 0.5em;
            font-size: var(--lumo-font-size-m);
        }
        .available { color: var(--lumo-success-color); }
        .uptodate { color: var(--lumo-contrast-60pct); }
        .unavailable { color: var(--lumo-error-color); }
        .version { font-weight: bold; }
        .actions {
            display: flex;
            gap: 0.5em;
            align-items: center;
        }
        .warning {
            color: var(--lumo-warning-text-color, var(--lumo-error-text-color));
        }
        table {
            border-collapse: collapse;
            width: 100%;
        }
        th, td {
            text-align: left;
            padding: 0.3em 0.8em 0.3em 0;
            border-bottom: 1px solid var(--lumo-contrast-10pct);
            font-family: var(--lumo-font-family);
        }
        td.mono { font-family: monospace; }
        .from { color: var(--lumo-error-text-color); }
        .to { color: var(--lumo-success-text-color); }
        pre {
            margin: 0;
            padding: 0.5em;
            overflow: auto;
            background: var(--lumo-contrast-5pct);
            font-size: var(--lumo-font-size-s);
        }
        .add { color: var(--lumo-success-text-color); }
        .del { color: var(--lumo-error-text-color); }
        .hunk { color: var(--quarkus-blue, var(--lumo-primary-text-color)); }
        .file { font-weight: bold; }
    `;

    static properties = {
        _report: { state: true },
        _checking: { state: true },
        _preview: { state: true },
        _previewing: { state: true },
        _applying: { state: true },
        _applied: { state: true }
    };

    constructor() {
        super();
        updateWhenLocaleChanges(this);
        this._report = null;
        this._checking = false;
        this._preview = null;
        this._previewing = false;
        this._applying = false;
        this._applied = null;
    }

    connectedCallback() {
        super.connectedCallback();
        this._check(false);
    }

    hotReload() {
        // after a restart (e.g. following an applied update) the project state may have changed
        this._applying = false;
        this._check(false);
    }

    _check(refresh) {
        this._checking = true;
        this.jsonRpc.checkForUpdates({ refresh: String(refresh) }).then(r => {
            this._report = r.result;
            window.dispatchEvent(new CustomEvent('project-update-checked', { detail: r.result }));
        }).catch(e => {
            this._report = { status: 'UNAVAILABLE', message: e?.error?.message };
        }).finally(() => {
            this._checking = false;
        });
    }

    render() {
        if (!this._report) {
            return html`<span>${msg('Checking for updates...', { id: 'project-update-checking' })}</span>
                        <vaadin-progress-bar indeterminate></vaadin-progress-bar>`;
        }
        return html`
            ${this._renderStatus()}
            ${this._renderJavaWarning()}
            ${this._renderBomUpdates()}
            ${this._renderExtensionUpdates()}
            ${this._renderUpdateActions()}
            ${this._renderPreview()}`;
    }

    _renderStatus() {
        const r = this._report;
        let icon, clazz, text;
        switch (r.status) {
            case 'UPDATES_AVAILABLE':
                icon = 'font-awesome-solid:circle-arrow-up';
                clazz = 'available';
                text = html`${msg('An update is available:', { id: 'project-update-status-available' })}
                    <span class="version">${r.currentPlatformVersion}</span> &rarr;
                    <span class="version">${r.recommendedPlatformVersion}</span>`;
                break;
            case 'UP_TO_DATE':
                icon = 'font-awesome-solid:circle-check';
                clazz = 'uptodate';
                text = html`${msg('The project is up to date', { id: 'project-update-status-uptodate' })}
                    (<span class="version">${r.currentPlatformVersion}</span>)`;
                break;
            case 'NO_EXTENSIONS':
                icon = 'font-awesome-solid:circle-info';
                clazz = 'uptodate';
                text = msg('No Quarkus extensions were found among the project dependencies', { id: 'project-update-status-noextensions' });
                break;
            case 'DEVELOPMENT_VERSION':
                icon = 'font-awesome-solid:circle-info';
                clazz = 'uptodate';
                text = html`${msg('This project uses a development build of Quarkus, updates are not checked', { id: 'project-update-status-development' })}
                    (<span class="version">${r.currentPlatformVersion}</span>)`;
                break;
            case 'MISSING_QUARKUS_PLATFORM_BOM':
                icon = 'font-awesome-solid:circle-info';
                clazz = 'uptodate';
                text = msg('The project does not import a Quarkus platform BOM, it can not be checked', { id: 'project-update-status-nobom' });
                break;
            default:
                icon = 'font-awesome-solid:triangle-exclamation';
                clazz = 'unavailable';
                text = r.message || msg('Unable to check for updates', { id: 'project-update-status-unavailable' });
        }
        return html`<div class="status ${clazz}">
                <vaadin-icon icon="${icon}"></vaadin-icon>
                <span>${text}</span>
                <div class="check">
                    ${this._checking ? html`<vaadin-progress-bar indeterminate style="width: 6em"></vaadin-progress-bar>` : ''}
                    <vaadin-button theme="small" ?disabled=${this._checking} @click=${() => this._check(true)}>
                        <vaadin-icon icon="font-awesome-solid:rotate" slot="prefix"></vaadin-icon>
                        ${msg('Check again', { id: 'project-update-check-again' })}
                    </vaadin-button>
                </div>
            </div>`;
    }

    _renderJavaWarning() {
        const r = this._report;
        if (r.minJavaVersion && r.projectJavaVersion && r.minJavaVersion > r.projectJavaVersion) {
            return html`<div class="warning">
                ${msg(str`Some of the updated extensions require Java ${r.minJavaVersion} (the project uses ${r.projectJavaVersion}).`, { id: 'project-update-java-warning' })}
            </div>`;
        }
    }

    _renderBomUpdates() {
        const updates = this._report.bomUpdates;
        if (!updates || updates.length === 0) {
            return;
        }
        return html`<h3>${msg('Suggested platform BOM updates', { id: 'project-update-boms' })}</h3>
            ${this._renderChangeTable(updates)}`;
    }

    _renderExtensionUpdates() {
        // extensions synced with the BOM are updated together with the platform, they do not need attention
        const updates = (this._report.extensionUpdates || []).filter(u => u.op !== '=');
        if (updates.length === 0) {
            return;
        }
        return html`<h3>${msg('Suggested extension updates', { id: 'project-update-extensions' })}</h3>
            ${this._renderChangeTable(updates)}`;
    }

    _renderChangeTable(updates) {
        return html`<table>
            <tr>
                <th></th>
                <th>${msg('Artifact', { id: 'project-update-artifact' })}</th>
                <th>${msg('Current', { id: 'project-update-current' })}</th>
                <th>${msg('Recommended', { id: 'project-update-recommended' })}</th>
            </tr>
            ${updates.map(u => html`<tr>
                <td class="mono">${u.op}</td>
                <td class="mono">${u.artifact}${u.newArtifact ? html` &rarr; ${u.newArtifact}` : ''}</td>
                <td class="mono from">${u.from || ''}</td>
                <td class="mono to">${u.to || ''}</td>
            </tr>`)}
        </table>`;
    }

    _renderUpdateActions() {
        if (this._report.status !== 'UPDATES_AVAILABLE' || !this._report.canApply) {
            return;
        }
        if (this._applied) {
            return html`<div class="status available">
                    <vaadin-icon icon="font-awesome-solid:circle-check"></vaadin-icon>
                    <span>${msg(str`The update was applied to ${this._applied.length} file(s). Dev UI reloads once dev mode has restarted.`, { id: 'project-update-applied' })}</span>
                </div>`;
        }
        const hasPatch = this._preview && this._preview.patch;
        return html`<div class="actions">
                <vaadin-button theme="${hasPatch ? '' : 'primary'}" ?disabled=${this._previewing || this._applying}
                        @click=${this._previewUpdate}>
                    <vaadin-icon icon="font-awesome-solid:eye" slot="prefix"></vaadin-icon>
                    ${msg('Preview update', { id: 'project-update-preview' })}
                </vaadin-button>
                ${hasPatch ? html`<vaadin-button theme="primary success" ?disabled=${this._applying}
                        @click=${this._applyUpdate}>
                    <vaadin-icon icon="font-awesome-solid:check" slot="prefix"></vaadin-icon>
                    ${msg('Apply update', { id: 'project-update-apply' })}
                </vaadin-button>` : ''}
            </div>
            ${this._previewing ? html`<span>${msg('Running the update recipes with OpenRewrite in dry-run mode, this can take a few minutes...', { id: 'project-update-previewing' })}</span>
                <vaadin-progress-bar indeterminate></vaadin-progress-bar>` : ''}
            ${this._applying ? html`<vaadin-progress-bar indeterminate></vaadin-progress-bar>` : ''}`;
    }

    _previewUpdate() {
        this._previewing = true;
        this._preview = null;
        this.jsonRpc.previewUpdate().then(r => {
            this._preview = r.result;
            if (!r.result.success) {
                notifier.showErrorMessage(r.result.message);
            }
        }).catch(e => {
            notifier.showErrorMessage(e?.error?.message);
        }).finally(() => {
            this._previewing = false;
        });
    }

    _applyUpdate() {
        this._applying = true;
        // Dev mode may restart before the response arrives (the request then never completes), so the reload on
        // reconnect is requested up front and cancelled if the update is not applied
        window.dispatchEvent(new CustomEvent('project-update-applied'));
        this.jsonRpc.applyUpdate({ patchId: this._preview.patchId }).then(r => {
            if (r.result.success) {
                this._applied = r.result.changedFiles;
                this._preview = null;
                notifier.showSuccessMessage(msg('The update was applied', { id: 'project-update-applied-notification' }));
            } else {
                window.dispatchEvent(new CustomEvent('project-update-failed'));
                notifier.showErrorMessage(r.result.message);
            }
        }).catch(e => {
            window.dispatchEvent(new CustomEvent('project-update-failed'));
            notifier.showErrorMessage(e?.error?.message);
        }).finally(() => {
            this._applying = false;
        });
    }

    _renderPreview() {
        const p = this._preview;
        if (!p) {
            return;
        }
        return html`
            ${p.message ? html`<div class="${p.success ? '' : 'warning'}">${p.message}</div>` : ''}
            ${p.patch ? html`<h3>${msg('Changes', { id: 'project-update-changes' })}</h3>
                <pre>${p.patch.split('\n').map(l => this._renderPatchLine(l))}</pre>` : ''}
            ${p.output ? html`<vaadin-details summary="${msg('Update output', { id: 'project-update-output' })}">
                <pre>${p.output}</pre></vaadin-details>` : ''}
            ${p.rewriteLog ? html`<vaadin-details summary="${msg('OpenRewrite log', { id: 'project-update-rewrite-log' })}">
                <pre>${p.rewriteLog}</pre></vaadin-details>` : ''}`;
    }

    _renderPatchLine(line) {
        let clazz = '';
        if (line.startsWith('diff --git') || line.startsWith('+++') || line.startsWith('---')) {
            clazz = 'file';
        } else if (line.startsWith('@@')) {
            clazz = 'hunk';
        } else if (line.startsWith('+')) {
            clazz = 'add';
        } else if (line.startsWith('-')) {
            clazz = 'del';
        }
        return html`<span class="${clazz}">${line}</span>\n`;
    }
}
customElements.define('qwc-project-update', QwcProjectUpdate);
