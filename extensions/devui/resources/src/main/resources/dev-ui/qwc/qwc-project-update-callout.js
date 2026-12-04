import { QwcHotReloadElement, html, css } from 'qwc-hot-reload-element';
import { JsonRpc } from 'jsonrpc';
import '@vaadin/button';
import '@vaadin/icon';
import '@vaadin/dialog';
import { dialogHeaderRenderer, dialogRenderer } from '@vaadin/dialog/lit.js';
import 'qwc/qwc-project-update.js';
import { msg, str, updateWhenLocaleChanges } from 'localization';

/**
 * The callout next to the Quarkus version in the menu: shown when a newer Quarkus version is available for this
 * project, it opens the update dialog.
 */
export class QwcProjectUpdateCallout extends QwcHotReloadElement {

    // The update actions only exist in local dev mode, the callout stays hidden when they are not available
    jsonRpc = new JsonRpc("devui-project-update", false);

    static styles = css`
        .callout {
            cursor: pointer;
            font-size: var(--lumo-font-size-xxs);
            font-weight: 600;
            line-height: 1;
            padding: 3px 6px;
            border-radius: var(--lumo-border-radius-s);
            color: var(--lumo-success-contrast-color);
            background: var(--lumo-success-color);
            white-space: nowrap;
            border: none;
        }
        .callout:hover {
            filter: brightness(1.1);
        }
    `;

    static properties = {
        _report: { state: true },
        _dialogOpened: { state: true }
    };

    constructor() {
        super();
        updateWhenLocaleChanges(this);
        this._report = null;
        this._dialogOpened = false;
        this._onUpdateCheck = (e) => { this._report = e.detail; };
        this._onUpdateApplied = () => { this._reloadOnReconnect = true; };
        this._onUpdateFailed = () => { this._reloadOnReconnect = false; };
        this._reloadOnReconnect = false;
    }

    connectedCallback() {
        super.connectedCallback();
        // The dialog shares its result, so the callout follows a "check again"
        window.addEventListener('project-update-checked', this._onUpdateCheck);
        window.addEventListener('project-update-applied', this._onUpdateApplied);
        window.addEventListener('project-update-failed', this._onUpdateFailed);
        this.hotReload();
    }

    disconnectedCallback() {
        window.removeEventListener('project-update-checked', this._onUpdateCheck);
        window.removeEventListener('project-update-applied', this._onUpdateApplied);
        window.removeEventListener('project-update-failed', this._onUpdateFailed);
        super.disconnectedCallback();
    }

    hotReload() {
        if (this._reloadOnReconnect) {
            // After an update dev mode restarts on the new Quarkus version, which comes with its own Dev UI
            window.location.reload();
            return;
        }
        // An error means the update actions are not available (anymore), e.g. not in local dev mode
        this.jsonRpc.checkForUpdates()
            .then(r => { this._report = r.result; })
            .catch(() => { this._report = null; });
    }

    render() {
        const showCallout = this._report && this._report.updateAvailable;
        return html`
            ${showCallout ? html`<button class="callout"
                    title="${msg(str`Quarkus ${this._report.recommendedPlatformVersion} is available`, { id: 'project-update-available-title' })}"
                    @click="${() => (this._dialogOpened = true)}">
                    ${msg('Update available', { id: 'project-update-callout' })}
                </button>` : ''}
            <vaadin-dialog
                resizable
                draggable
                width="min(1100px, 90vw)"
                height="min(800px, 85vh)"
                header-title="${msg('Quarkus update', { id: 'project-update-dialog-title' })}"
                .opened="${this._dialogOpened}"
                @opened-changed="${(e) => { this._dialogOpened = e.detail.value; }}"
                ${dialogHeaderRenderer(() => html`
                    <vaadin-button theme="tertiary" @click="${() => (this._dialogOpened = false)}">
                        <vaadin-icon icon="font-awesome-solid:xmark"></vaadin-icon>
                    </vaadin-button>`, [])}
                ${dialogRenderer(() => html`<qwc-project-update></qwc-project-update>`, [])}
            ></vaadin-dialog>`;
    }
}
customElements.define('qwc-project-update-callout', QwcProjectUpdateCallout);
