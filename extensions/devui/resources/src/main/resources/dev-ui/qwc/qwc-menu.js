import { LitElement, html, css} from 'lit';
import { html as staticHtml, unsafeStatic } from 'lit/static-html.js';
import { devuiState } from 'devui-state';
import { observeState } from 'lit-element-state';
import { RouterController } from 'router-controller';
import { StorageController } from 'storage-controller';
import '@vaadin/icon';
import '@vaadin/context-menu';
import 'qwc/qwc-project-update-callout.js';
import { msg, updateWhenLocaleChanges, dynamicMsg } from 'localization';

/**
 * This component represent the Dev UI left menu
 * It creates the menuItems during build and dynamically add the routes and import the relevant components
 */
export class QwcMenu extends observeState(LitElement) {
    routerController = new RouterController(this);
    storageControl = new StorageController(this);

    static styles = css`
            .left {
                height: 100%;
                display: flex;
                flex-direction: column;
                justify-content: space-between;
                border-right: 1px solid var(--lumo-contrast-5pct);
                background: var(--lumo-base-color);
            }

            .menu {
                height: 100%;
                display: flex;
                flex-direction: column;
                padding: 8px 6px;
                gap: 2px;
                overflow-y: auto;
                overflow-x: hidden;
                transition: width var(--devui-transition-normal, 0.2s ease);
            }

            .menuSizeControl {
                cursor: pointer;
                color: var(--lumo-contrast-20pct);
                transition: color var(--devui-transition-fast, 0.15s ease);
            }

            .menuSizeControl:hover {
                color: var(--lumo-primary-color);
            }

            @media screen and (max-width: 1280px) {
                .menuSizeControl, .quarkusVersion, .item-text {
                    display: none;
                }
                .menu, .left {
                    width: 42px!important;
                }
                vaadin-icon {
                    width: var(--lumo-icon-size-s);
                    height: var(--lumo-icon-size-s);
                }
            }

            .item {
                display: flex;
                flex-direction: row;
                align-items:center;
                padding: 8px 10px;
                gap: 10px;
                cursor: pointer;
                border-left: none;
                color: var(--lumo-contrast-60pct);
                height: 20px;
                text-decoration: none;
                justify-content: space-between;
                margin: 0;
                border-radius: var(--devui-radius-md, 8px);
                transition: background-color var(--devui-transition-fast, 0.15s ease),
                            color var(--devui-transition-fast, 0.15s ease),
                            box-shadow var(--devui-transition-fast, 0.15s ease);
                position: relative;
            }

            .item:hover {
                background-color: var(--lumo-contrast-5pct);
                color: var(--lumo-contrast-90pct);
            }

            .selected {
                background-color: var(--lumo-primary-color-10pct);
                color: var(--lumo-primary-text-color);
                font-weight: 500;
                cursor: default;
            }

            .selected:hover {
                background-color: var(--lumo-primary-color-10pct);
                color: var(--lumo-primary-text-color);
            }

            .item vaadin-icon {
                flex-shrink: 0;
                width: var(--lumo-icon-size-s);
                height: var(--lumo-icon-size-s);
            }

            .itemref{
                color: var(--lumo-contrast-90pct);
                text-decoration: none;
            }

            .hidden {
                display:none;
            }

            .bottom {
                display: flex;
                flex-direction: row;
                align-items: center;
                padding: 8px 6px;
                border-top: 1px solid var(--lumo-contrast-5pct);
            }

            .quarkusVersion {
                padding-left: 5px;
                width: 100%;
                display: flex;
                align-items: center;
                gap: 6px;
            }

            .quarkusVersion span {
                cursor: pointer;
                font-size: var(--lumo-font-size-xs);
                color: var(--lumo-contrast-40pct);
                transition: color var(--devui-transition-fast, 0.15s ease);
            }

            .quarkusVersion span:hover {
                color: var(--lumo-primary-color);
            }

            /* Tooltip for collapsed menu */
            .item[title] {
                position: relative;
            }
        `;

    static properties = {
        _show: {state: true},
        _selectedPage: {attribute: false},
        _width: {state: true},
        _customMenuNamespaces: {state: true},
        _dynamicMenuNamespaces: {state: true}
    };

    constructor() {
        super();
        updateWhenLocaleChanges(this);
        // TODO, Use state for location
        window.addEventListener('vaadin-router-location-changed', (event) => {
            this._updateSelection(event);
        });
        window.addEventListener('storage-changed', (event) => {
            this._storageChange(event);
        });
        this._customMenuNamespaces = [];
        this._dynamicMenuNamespaces = null;
    }

    connectedCallback() {
        super.connectedCallback();
        this._selectedPage = "devui-extensions"; // default
        this._dynamicMenuNamespaces = this._restoreDynamicMenuItems();
        this._restoreState();
    }

    _restoreState(){
        const storedState = this.storageControl.get("state");
        if(storedState && storedState === "small"){
            this._smaller();
        }else{
            this._larger();
        }
    }

    _updateSelection(event){
        let currentPage = this.routerController.getCurrentPage();
        this._selectedPage = currentPage.namespace;
        this._selectedPageIsMax = !currentPage.includeInMenu; // TODO: introduce new property called isMaxView ?
    }

    render() {
        this._customMenuNamespaces = [];
        let classnames = this._getClassNamesForMenu();
        return html`
            <div class="${classnames}">
                <div class="menu" style="width: ${this._width}px;" @dblclick=${this._doubleClicked} @dragover="${this._handleDragOver}" @drop="${this._handleDrop}">
                    ${devuiState.menu.map((menuItem, index) =>
                        html`${this._renderItem(menuItem, index)}`
                    )}
                    ${this._dynamicMenuNamespaces.map((page) =>
                        html`${this._renderCustomItem(page, -1)}`
                    )}
                </div>

                ${this._renderBottom()}
            </div>`;
    }

    _handleDragOver(event) {
        event.preventDefault();
    }

    _handleDrop(event) {
        event.preventDefault();

        const data = event.dataTransfer.getData('application/json');
        if(data){
            const customMenu = JSON.parse(data);

            let storedMenu = this._restoreDynamicMenuItems();

            const index = storedMenu.findIndex(obj => obj.id === customMenu.id);
            if (index === -1) {
                storedMenu.push(customMenu);
            }

            this._storeDynamicMenuItems(storedMenu);
            this._dynamicMenuNamespaces = this._restoreDynamicMenuItems();
        }
    }

    _restoreDynamicMenuItems(){
        let menu = this.storageControl.get('customPageLinks');
        if(menu){
            return JSON.parse(menu);
        }else{
            return [];
        }
    }

    _storeDynamicMenuItems(menu){
        this.storageControl.set('customPageLinks', JSON.stringify(menu));
    }

    _renderBottom(){
        return html`<div class="bottom">
                        ${this._renderVersion()}
                        ${this._renderIcon("chevron-left", "smaller")}
                        ${this._renderIcon("chevron-right", "larger")}
                    </div>`;
    }

    _renderVersion(){
        if(this._show){
            return html`<div class="quarkusVersion">
                            <span @click="${this._quarkus}">Quarkus ${devuiState.applicationInfo.quarkusVersion}</span>
                            <qwc-project-update-callout></qwc-project-update-callout>
                        </div>`;
        }
    }

    _renderCustomItem(page, i){
        if(page){
            const index = devuiState.cards.active.findIndex(obj => obj.namespace === page.namespace); // Only show if that extension is added
            if (index !== -1) {

                let extensionName = "";
                if(page.metadata && page.metadata.extensionName){
                    extensionName = page.metadata.extensionName;
                }

                let text = msg('Remove', { id: 'menu-remove-context-item' });

                let items = [{ text: text, action: 'remove', id: page.id , namespace: page.namespace}];
                return html`<vaadin-context-menu .items=${items} @item-selected=${this._handleContextMenu} title="${extensionName}">
                            ${this._renderItem(page, -1, 'page')}
                        </vaadin-context-menu>`;
            }
        }
    }

    _handleContextMenu(event){
        const selectedItem = event.detail.value;
        if (selectedItem && selectedItem.action === 'remove') {
            let storedMenu = this._restoreDynamicMenuItems();
            const index = storedMenu.findIndex(obj => obj.id === selectedItem.id);
            if (index !== -1) {
                storedMenu.splice(index, 1);
            }
            this._storeDynamicMenuItems(storedMenu);
            this._dynamicMenuNamespaces = this._restoreDynamicMenuItems();
        }
    }

    _storageChange(event){
        if(event.detail.method === "remove" && event.detail.key.startsWith("qwc-menu-")){
            this._dynamicMenuNamespaces = this._restoreDynamicMenuItems();
            this._restoreState();
        }
    }

    _renderItem(page, index, dynamicNamespace='menu'){
        if(dynamicNamespace!='menu'){

        }
        var defaultSelection = false;
        if(index===0)defaultSelection = true;
        if(page.componentRef){
            import(page.componentRef);
            this.routerController.addRouteForMenu(page, defaultSelection);
        }

        // Each namespace has one place on the menu
        if(!this._customMenuNamespaces.includes(page.namespace)){
            this._customMenuNamespaces.push(page.namespace);
            let displayName = "";
            if(this._show){
                if(page.namespaceLabel){
                    displayName = dynamicMsg(dynamicNamespace, page.namespaceLabel);
                }else{
                    displayName = dynamicMsg(dynamicNamespace, page.title);
                }
            }

            let classnames = this._getClassNamesForMenuItem(page, index);

            // Add tooltip when collapsed
            let tooltipName = "";
            if(!this._show){
                if(page.namespaceLabel){
                    tooltipName = dynamicMsg(dynamicNamespace, page.namespaceLabel);
                }else{
                    tooltipName = dynamicMsg(dynamicNamespace, page.title);
                }
            }

            return html`<div class="${classnames}" title="${tooltipName}" @click=${() => this.routerController.go(page)}>
                    <div>
                        <vaadin-icon icon="${page.icon}"></vaadin-icon>
                        <span class="item-text" data-page="${page.componentName}">${displayName}</span>
                    </div>
                    ${this._renderMenuAction(page, classnames)}
                </div>`;
        }
    }

    _renderMenuAction(page, classnames){
        if(page.menuActionComponent && this._show && classnames.includes("selected")){
            import(`./${page.menuActionComponent}.js`);

            const tagName = unsafeStatic(page.menuActionComponent);
            return staticHtml`<${tagName}></${tagName}>`;
        }
    }

    _getClassNamesForMenu(){
        if(this._selectedPageIsMax){
            return "hidden";
        }
        return "left";
    }

    _getClassNamesForMenuItem(page, index){
        if(!page.includeInMenu ){
            return "hidden";
        }

        const selected = this._selectedPage === page.namespace;
        if(selected){
            return "item selected";
        }

        // Else check for default
        let pages = devuiState.menu;
        let hasMenuItem = false;
        for (let i = 0; i < pages.length; i++) {
            if(this._selectedPage === pages[i].namespace){
                hasMenuItem = true;
            }
        }
        if(!hasMenuItem){
            // Check the dynamic pages
            hasMenuItem = this._dynamicMenuNamespaces.some(item => item.namespace === this._selectedPage);
        }

        if(!hasMenuItem && index === 0){
            return "item selected";
        }

        return "item";
    }

    _renderIcon(icon, action){
        if(action === "smaller" && this._show){
            return html`
                <vaadin-icon class="menuSizeControl" icon="font-awesome-solid:${icon}" @click="${this._changeMenuSize}" data-action="${action}"></vaadin-icon>
            `;
        }else if(action === "larger" && !this._show){
            return html`
                <vaadin-icon class="menuSizeControl" icon="font-awesome-solid:${icon}" @click="${this._changeMenuSize}" data-action="${action}"></vaadin-icon>
            `;
        }
    }

    _doubleClicked(e) {
        if(e.target.tagName.toLowerCase() === "div"){
            if(this._show){
                this._smaller();
            }else {
                this._larger();
            }
        }
    }

    _changeMenuSize(e){
        if(e.target.dataset.action === "smaller"){
            this._smaller();
        }else{
            this._larger();
        }
        this.requestUpdate();
    }

    _smaller() {
        this._show = false;
        this._width = 50;
        this.storageControl.set('state', "small");
    }

    _larger() {
        this._show = true;
        this._width = 240;
        this.storageControl.set('state', "large");
    }

    _quarkus(e) {
        window.open("https://quarkus.io", '_blank').focus();
    }
}

customElements.define('qwc-menu', QwcMenu);
