import QtQuick
import QtQuick.Controls.Basic as C
import QtQuick.Layouts
import QtQuick.Dialogs
import ModernQt

Window {
    id: win
    visible: true
    title: "Stillkey"
    width: Math.max(minimumWidth, Math.min(1080, Screen.desktopAvailableWidth - 40))
    height: Math.max(minimumHeight, Math.min(740, Screen.desktopAvailableHeight - 60))
    minimumWidth: 840
    minimumHeight: 610
    readonly property bool dark: Theme.dark
    color: dark ? "#141d20" : "#ffffff"
    readonly property color ink: dark ? "#edf6f3" : "#132e2b"
    readonly property color sub: dark ? "#a5bbb6" : "#526c67"
    readonly property color line: dark ? "#304143" : "#dce6e3"
    readonly property color pine: dark ? "#81e6c1" : "#096855"
    readonly property color selectedRow: dark ? "#1c433b" : "#dcefe9"
    readonly property color hoveredRow: dark ? "#1a2c2d" : "#ebf2ef"
    property string page: "view"
    property string uid: ""
    property var preview: ({})
    property var share: ({})
    property string restorePath: ""
    property string query: ""
    readonly property var matches: store.rows.filter(r =>
        [r.title,r.user,r.url].join(" ").toLowerCase().includes(query.toLowerCase().trim()))
    readonly property var item: matches.find(r => r.uid === uid) || matches[0] || ({})
    function go(next) {
        if (next !== "view") toast.hide()
        if (page === "import") store.run("discard", {})
        if (next !== "share") share = {}
        page = next
    }
    function first() {
        uid = ""
        query = ""
        go("view")
    }
    onVisibilityChanged: if (visibility === Window.Minimized) store.lock()
    Component.onCompleted: {
        Theme.mode = Qt.binding(() => store.themeMode)
        Theme.fontFamily = "Segoe UI"
        Theme.background = Qt.binding(() => win.color)
        Theme.surface = Qt.binding(() => win.dark ? "#0e171a" : "#f6f9f8")
        Theme.surfaceRaised = Qt.binding(() => win.dark ? "#233235" : "#f5f5f5")
        Theme.primary = Qt.binding(() => win.pine)
        Theme.primaryForeground = Qt.binding(() => win.dark ? "#0b3028" : "#ffffff")
        Theme.primaryHover = Qt.binding(() => win.dark ? "#9aefcf" : "#075645")
        Theme.primaryPressed = Qt.binding(() => win.dark ? "#60ceaa" : "#073f35")
        Theme.focusRing = Qt.binding(() => win.dark ? "#5fd7b0" : "#269578")
        Theme.foreground = Qt.binding(() => win.ink)
        Theme.muted = Qt.binding(() => win.sub)
        Theme.disabledForeground = Qt.binding(() => win.dark ? "#8da09f" : "#6e7674")
        Theme.border = Qt.binding(() => win.dark ? "#465d60" : "#cddbd6")
        Theme.input = Qt.binding(() => win.dark ? "#1b292d" : "#ffffff")
        Theme.inputHover = Qt.binding(() => win.dark ? "#243539" : "#f4f8f6")
        Theme.inputPressed = Qt.binding(() => win.dark ? "#30464a" : "#e5eeeb")
        Theme.secondary = Qt.binding(() => win.dark ? "#253538" : "#eef5f2")
        Theme.motionEnabled = systemMotion
    }
    Connections {
        target: store
        function onReset() {
            win.first()
            win.restorePath = ""
            toast.hide()
            files.close()
            folders.close()
            backup.close()
        }
        function onExpired() { if (win.page === "share") win.go("view") }
        function onNotice(message, error) { toast.show(message,error) }
    }
    Shortcut { sequence: "Ctrl+L"; onActivated: store.lock() }
    Shortcut { sequence: "Escape"; enabled: store.opened && win.page !== "view"; onActivated: win.go("view") }
    component Label: Text {
        font.family: Theme.fontFamily
        font.pixelSize: 14
        color: win.ink
        textFormat: Text.PlainText
        elide: Text.ElideRight
    }
    component Hint: Label {
        color: win.sub
        wrapMode: Text.Wrap
        lineHeight: 1.14
        Layout.fillWidth: true
    }
    component Heading: Label {
        font.pixelSize: 27
        font.weight: Font.DemiBold
        Layout.fillWidth: true
    }
    component Caption: Label {
        font.pixelSize: 13
        font.weight: Font.DemiBold
    }
    component Button: MButton { size: "large"; variant: "outline" }
    component Primary: Button { variant: "primary" }
    component ThemePicker: Rectangle {
        implicitWidth: choices.width + 8
        implicitHeight: choices.height + 8
        color: Theme.surfaceRaised
        radius: 10
        Row {
            id: choices
            anchors.centerIn: parent
            spacing: 2
            Repeater {
                model: ["Light", "Dark", "System"]
                MButton {
                    required property string modelData
                    readonly property string mode: modelData.toLowerCase()
                    objectName: "theme-" + mode
                    text: modelData
                    size: "small"
                    font.pixelSize: 13
                    variant: store.themeMode === mode ? "primary" : "ghost"
                    Accessible.name: modelData + " theme"
                    Accessible.checkable: true
                    Accessible.checked: store.themeMode === mode
                    onClicked: store.themeMode = mode
                }
            }
        }
    }
    component Field: MTextField { Layout.fillWidth: true; size: "large"; maximumLength: 32000 }
    component Secret: Field {
        echoMode: TextInput.Password
        passwordMaskDelay: 0
        inputMethodHints: Qt.ImhHiddenText | Qt.ImhSensitiveData | Qt.ImhNoPredictiveText
        maximumLength: 1024
    }
    component Brand: Row {
        property bool inverse: false
        spacing: 10
        Rectangle {
            width: 37; height: 37; radius: 11; color: "#83e6c1"
            Mark { anchors.fill: parent }
        }
        Label {
            text: "Stillkey"
            anchors.verticalCenter: parent.verticalCenter
            font.pixelSize: 23
            font.weight: Font.DemiBold
            font.letterSpacing: -.6
            color: parent.inverse ? "#ffffff" : win.ink
        }
    }
    component Spacer: Item { Layout.fillHeight: true }
    component Gap: Item { Layout.fillWidth: true }
    component Rule: Rectangle { Layout.fillWidth: true; implicitHeight: 1; color: win.line }
    component Back: Button { text: "Back"; variant: "ghost"; onClicked: win.go("view") }
    component Avatar: Rectangle {
        property string name: ""
        property string iconData: ""
        implicitHeight: 40
        implicitWidth: implicitHeight
        radius: width*.32
        readonly property int n: (name.charCodeAt(0) || 0) % 5
        color: (win.dark ? ["#214c40","#3a3455","#513b29","#293f59","#50343e"]
                         : ["#d9f5eb","#ebe7fa","#fde9d7","#dfedff","#fce2e7"])[n]
        Image {
            id: siteImage
            anchors.centerIn: parent
            width: parent.width * .76
            height: width
            source: parent.iconData
            fillMode: Image.PreserveAspectFit
            cache: false
        }
        Label {
            visible: siteImage.status !== Image.Ready
            anchors.centerIn: parent
            text: parent.name.slice(0,1).toUpperCase()
            font.pixelSize: parent.width*.46
            font.weight: Font.DemiBold
            color: (win.dark ? ["#96f1c8","#cbbfff","#ffc68f","#a4d5ff","#ffb5c5"]
                             : ["#12634a","#55478b","#8d4818","#274c83","#8a3c50"])[parent.n]
        }
    }
    Loader {
        anchors.fill: parent
        sourceComponent: store.opened ? workspace : gate
    }
    Component {
        id: gate
        RowLayout {
            spacing: 0
            Rectangle {
                Layout.preferredWidth: win.width*.42
                Layout.fillHeight: true
                color: win.dark ? "#0b302d" : "#103e39"
                clip: true
                Brand {
                    anchors { left: parent.left; top: parent.top; margins: 38 }
                    inverse: true
                    opacity: lockDial.intro
                    transform: Translate { y: 7 * (1 - lockDial.intro) }
                }
                Dial {
                    id: lockDial
                    objectName: "lockDial"
                    anchors.centerIn: parent
                    width: Math.min(parent.width*.68, parent.height*.41)
                    motion: systemMotion && Theme.motionEnabled && win.visibility !== Window.Minimized
                }
                Column {
                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 38 }
                    spacing: 7
                    opacity: lockDial.caption
                    transform: Translate { y: 9 * (1 - lockDial.caption) }
                    Label { text: "Local by design"; color: "#f3fffb"; font.pixelSize: 23; font.weight: Font.DemiBold }
                    Label { text: "KDBX 4    /    AES-256    /    Argon2id"; font.pixelSize: 13; color: "#a9d8cb" }
                }
            }
            Item {
                Layout.fillWidth: true; Layout.fillHeight: true
                ThemePicker {
                    anchors { top: parent.top; right: parent.right; margins: 20 }
                }
                ColumnLayout {
                    anchors.centerIn: parent
                    anchors.verticalCenterOffset: store.addingVault ? 30 : 0
                    width: Math.min(380, parent.width-76)
                    spacing: store.addingVault ? 7 : 10
                    property bool creating: store.addingVault || (!store.exists && !win.restorePath)
                    id: form
                    function submit() {
                        if (working) return
                        working = true
                        Qt.callLater(function() {
                            if (!master || !form.working) return
                            const args = {password: master.text, repeat: again.text, path: win.restorePath, name: newName.text}
                            master.clear(); again.clear()
                            form.working = false
                            store.run(form.creating ? "create" : win.restorePath ? "restore" : "unlock", args)
                        })
                    }
                    property bool working: false
                    Caption { text: form.creating ? "GET STARTED" : "PRIVATE VAULT"; color: win.pine; font.letterSpacing: 1.5 }
                    Heading { text: store.addingVault ? "Create new vault" : form.creating ? "Create your vault" : win.restorePath ? "Restore a vault" : "Welcome back"; font.pixelSize: 32 }
                    Hint { text: store.addingVault ? "Your existing vaults will stay locked and unchanged. Choose a new password of at least 16 characters." :
                                form.creating ? "Choose a unique passphrase of at least 16 characters. Six random words work well." :
                                win.restorePath ? "Open a trusted Stillkey backup. A local copy will be created." : "Enter your master password to unlock this device." }
                    Caption { text: "Vault name · visible when locked"; visible: store.addingVault }
                    Field { id: newName; objectName: "newName"; visible: store.addingVault; maximumLength: 40; placeholderText: "Name this vault"; onAccepted: master.forceActiveFocus() }
                    MComboBox {
                        objectName: "vaultSelector"
                        visible: !form.creating && store.exists
                        Layout.fillWidth: true
                        size: "large"
                        editable: false
                        model: store.vaultNames
                        currentIndex: store.vaultIndex
                        Accessible.name: "Select vault"
                        onActivated: index => {
                            store.run("chooseVault",{index:index})
                            master.forceActiveFocus()
                        }
                    }
                    Caption { text: "Master password" }
                    Secret {
                        id: master; objectName: "master"
                        placeholderText: form.creating ? "At least 16 characters" : "Enter master password"
                        Component.onCompleted: forceActiveFocus()
                        onAccepted: form.creating ? again.forceActiveFocus() : form.submit()
                    }
                    Caption { text: "Confirm master password"; visible: form.creating }
                    Secret { id: again; objectName: "confirm"; visible: form.creating; placeholderText: "Repeat master password"; onAccepted: form.submit() }
                    Item { implicitHeight: 4 }
                    Primary {
                        objectName: "submit"
                        Layout.fillWidth: true
                        text: form.working ? "Working…" : form.creating ? "Create vault" : win.restorePath ? "Restore vault" : "Unlock vault"
                        enabled: !form.working && master.length && (!form.creating || again.length) && (!store.addingVault || newName.text.trim().length)
                        onClicked: form.submit()
                    }
                    Hint {
                        horizontalAlignment: Text.AlignHCenter; font.pixelSize: 13
                        text: form.creating ? "Keep it safe. There is no password reset." : store.paired ? "Insert or reconnect your physical key to unlock." : "Forgot your password? You can start a separate vault."
                    }
                    Button {
                        objectName: "newVault"
                        visible: store.exists
                        Layout.alignment: Qt.AlignHCenter
                        variant: "link"
                        text: store.addingVault ? "Back to sign in" : "Create new vault"
                        enabled: !form.working
                        onClicked: {
                            store.run("newVault", {})
                            if (store.addingVault) newName.forceActiveFocus()
                            else master.forceActiveFocus()
                        }
                    }
                    Button {
                        Layout.alignment: Qt.AlignHCenter; variant: "link"; visible: !store.exists
                        text: win.restorePath ? "Cancel restore" : "Restore from a backup"
                        onClicked: { master.clear(); again.clear(); if (win.restorePath) win.restorePath = ""; else files.open() }
                    }
                    Connections { target: store; function onReset() { master.clear(); again.clear(); newName.clear(); form.working = false } }
                }
            }
        }
    }

    Component {
        id: workspace
        ColumnLayout {
            spacing: 0
            RowLayout {
                Layout.leftMargin: 24; Layout.rightMargin: 24
                Layout.preferredHeight: 76
                spacing: 9
                Brand {}
                Gap {}
                Button { text: "Import CSV"; variant: "ghost"; enabled: win.page === "view"; onClicked: files.open() }
                Button { text: "Android sync"; variant: "ghost"; enabled: win.page === "view"; onClicked: win.go("sync") }
                Button { objectName: "settings"; text: "Vault settings"; variant: "ghost"; enabled: win.page === "view"; onClicked: win.go("settings") }
                Button { text: "Lock"; onClicked: store.lock() }
            }
            Rule {}
            RowLayout {
                Layout.fillHeight: true
                spacing: 0
                Rectangle {
                    color: Theme.surface
                    Layout.preferredWidth: Math.min(380, win.width*.35)
                    Layout.fillHeight: true
                    ColumnLayout {
                        anchors.fill: parent; anchors.margins: 20
                        spacing: 14
                        RowLayout {
                            Layout.fillWidth: true
                            Heading { text: "Logins"; font.pixelSize: 22 }
                            Primary { objectName: "add"; text: "+  New"; enabled: win.page === "view"; onClicked: win.go("new") }
                        }
                        Field {
                            id: search; objectName: "search"
                            placeholderText: "Search logins"
                            enabled: win.page === "view"
                            text: win.query
                            onTextEdited: win.query = text
                            onAccepted: if (list.count) list.forceActiveFocus()
                        }
                        Shortcut { sequence: "Ctrl+F"; enabled: search.enabled; onActivated: { search.forceActiveFocus(); search.selectAll() } }
                        Label { color: win.sub; text: win.matches.length + (win.matches.length === 1 ? " login" : " logins"); font.pixelSize: 13 }
                        ListView {
                            id: list
                            Layout.fillWidth: true; Layout.fillHeight: true
                            clip: true; spacing: 4
                            enabled: win.page === "view"
                            model: win.matches
                            readonly property int selected: win.matches.findIndex(r=>r.uid === win.item.uid)
                            currentIndex: selected
                            function follow() {
                                if (selected >= 0) {
                                    forceLayout()
                                    positionViewAtIndex(selected, ListView.Contain)
                                }
                            }
                            onSelectedChanged: Qt.callLater(follow)
                            onCountChanged: Qt.callLater(follow)
                            Keys.onDownPressed: if (selected+1<count) win.uid = win.matches[selected+1].uid
                            Keys.onUpPressed: if (selected>0) win.uid = win.matches[selected-1].uid
                            C.ScrollBar.vertical: C.ScrollBar {}
                            delegate: C.ItemDelegate {
                                id: row
                                required property var modelData
                                width: ListView.view.width-6; height: 70
                                onClicked: win.uid = modelData.uid
                                background: Rectangle {
                                    radius: 10
                                    color: row.modelData.uid === win.item.uid && win.page !== "new" ? win.selectedRow : row.hovered ? win.hoveredRow : "transparent"
                                    border.color: row.visualFocus ? win.pine : "transparent"
                                }
                                contentItem: RowLayout {
                                    spacing: 12
                                    Avatar { name: row.modelData.title; iconData: row.modelData.icon }
                                    ColumnLayout {
                                        spacing: 3
                                        Caption { text: row.modelData.title; font.pixelSize: 15; Layout.fillWidth: true }
                                        Label { text: row.modelData.user || row.modelData.url || "No username"; color: win.sub; font.pixelSize: 13; Layout.fillWidth: true }
                                    }
                                }
                            }
                        }
                        Rule {}
                        RowLayout {
                            Rectangle { implicitWidth: 8; implicitHeight: 8; radius: 4; color: win.dark ? win.pine : "#239776" }
                            Label { text: store.vaultName; Layout.fillWidth: true; color: win.sub; font.pixelSize: 13 }
                            Label { text: "Ctrl + L to lock"; font.pixelSize: 12; color: win.sub }
                        }
                    }
                }
                Rectangle { Layout.fillHeight: true; implicitWidth: 1; color: win.line }
                C.ScrollView {
                    id: scroll
                    Layout.fillWidth: true; Layout.fillHeight: true
                    contentWidth: availableWidth
                    contentHeight: Math.max(availableHeight, panel.implicitHeight+58)
                    clip: true
                    Loader {
                        id: panel
                        width: Math.min(600, scroll.availableWidth-70)
                        x: (scroll.availableWidth-width)/2
                        y: 29
                        sourceComponent: {
                            switch(win.page) {
                            case "edit": case "new": return editor
                            case "import": return review
                            case "share": return qr
                            case "delete": return remove
                            case "sync": return sync
                            case "settings": return settings
                            case "usb": return physical
                            default: return win.item.uid ? detail : empty
                            }
                        }
                        onLoaded: scroll.contentItem.contentY = 0
                    }
                }
            }
        }
    }
    Component {
        id: empty
        ColumnLayout {
            spacing: 14
            Item { implicitHeight: Math.max(30,win.height*.13) }
            Rectangle {
                Layout.alignment: Qt.AlignHCenter; implicitWidth: 90; implicitHeight: 90; radius: 30; color: win.dark ? "#83e6c1" : "#daf5ea"
                Mark { anchors.fill: parent; anchors.margins: 7 }
            }
            Heading { horizontalAlignment: Text.AlignHCenter; text: win.query ? "No matching logins" : "Your vault is ready" }
            Hint { horizontalAlignment: Text.AlignHCenter; text: win.query ? "Try a different title, username or website." : "Save your first login or bring your browser passwords here." }
            RowLayout {
                Layout.alignment: Qt.AlignHCenter
                Button { text: win.query ? "Clear search" : "Import CSV"; onClicked: win.query ? win.first() : files.open() }
                Primary { text: "Add login"; onClicked: win.go("new") }
            }
        }
    }
    Component {
        id: detail
        ColumnLayout {
            id: details
            spacing: 17
            property bool revealed: false
            function hide() { revealed = false; hideTimer.stop() }
            Connections { target: win; function onItemChanged() { details.hide() } }
            Connections { target: store; function onInactive() { details.hide() } }
            Timer { id: hideTimer; interval: 12000; onTriggered: details.hide() }
            RowLayout {
                spacing: 15
                Avatar { name: win.item.title || ""; iconData: win.item.icon || ""; implicitHeight: 60 }
                Heading { text: win.item.title || "" }
                Button { text: "Edit"; onClicked: win.go("edit") }
            }
            Rule {}
            Caption { text: "Username" }
            RowLayout {
                Label { Layout.fillWidth: true; text: win.item.user || "None"; font.pixelSize: 16 }
                Button { text: "Copy"; enabled: !!win.item.user; onClicked: store.run("copy",{uid:win.item.uid,password:false}) }
            }
            Caption { text: "Password" }
            RowLayout {
                Label {
                    Layout.fillWidth: true; wrapMode: Text.WrapAnywhere
                    text: details.revealed ? store.field(win.item.uid,"password") : "••••••••••••"
                    font.family: "Consolas"; font.pixelSize: 17
                }
                Button { text: details.revealed ? "Hide" : "Show"; variant: "ghost"; onClicked: { details.revealed = !details.revealed; hideTimer.restart() } }
                Primary { text: "Copy password"; onClicked: store.run("copy",{uid:win.item.uid,password:true}) }
            }
            Rule {}
            RowLayout {
                ColumnLayout {
                    Caption { text: "Website" }
                    Hint { text: win.item.url || "None"; color: win.ink }
                }
                Button {
                    visible: !!win.item.site
                    objectName: "getIcon"
                    enabled: !store.iconBusy
                    text: store.iconBusy ? "Fetching…" : win.item.icon ? "Refresh icon" : "Get icon"
                    onClicked: iconPrompt.open()
                }
                Button {
                    visible: !!win.item.icon
                    enabled: !store.iconBusy
                    text: "Remove icon"
                    variant: "ghost"
                    onClicked: store.run("removeIcon", {uid: win.item.uid, site: win.item.site})
                }
            }
            C.Dialog {
                id: iconPrompt
                parent: C.Overlay.overlay
                anchors.centerIn: parent
                width: 380
                modal: true
                padding: 20
                background: Rectangle { color: win.color; border.color: win.line; radius: 10 }
                contentItem: ColumnLayout {
                    spacing: 16
                    Caption { text: "Download website icon?" }
                    Hint { text: "Contact " + (win.item.site || "") + " over HTTPS for /favicon.ico? The site will see your IP address. All logins for this host share one encrypted icon." }
                    RowLayout {
                        Gap {}
                        Button { text: "Cancel"; onClicked: iconPrompt.close() }
                        Primary { objectName: "downloadIcon"; text: "Download"; onClicked: {
                            iconPrompt.close()
                            store.run("fetchIcon", {uid: win.item.uid, site: win.item.site})
                        } }
                    }
                }
            }
            Caption { text: "Notes" }
            Hint { text: win.item.uid && store.field(win.item.uid,"notes") || "No notes"; color: win.ink }
            Rule {}
            RowLayout {
                Button { text: "Transfer via QR"; onClicked: {
                    const value = store.run("share",{uid:win.item.uid})
                    if (value.ok) { win.share = value; win.go("share") }
                } }
                Gap {}
                Button { text: "Delete"; variant: "ghost"; onClicked: win.go("delete") }
            }
        }
    }
    Component {
        id: editor
        ColumnLayout {
            id: edit
            readonly property bool existing: win.page === "edit"
            spacing: 9
            Heading { text: edit.existing ? "Edit login" : "New login" }
            Caption { text: "Title" }
            Field { id: name; objectName: "title"; text: edit.existing ? win.item.title : ""; placeholderText: "Service or account"; Component.onCompleted: forceActiveFocus() }
            Caption { text: "Username" }
            Field { id: login; objectName: "user"; text: edit.existing ? win.item.user : ""; placeholderText: "Username or email" }
            Caption { text: "Password" }
            RowLayout {
                Secret { id: pass; objectName: "secret"; maximumLength: 32000; text: edit.existing ? store.field(win.item.uid,"password") : ""; placeholderText: "Enter or generate" }
                Button { text: "Generate 24"; onClicked: pass.text = store.randomPassword(24) }
            }
            Caption { text: "Website" }
            Field { id: address; text: edit.existing ? win.item.url : ""; placeholderText: "https://" }
            Caption { text: "Notes" }
            C.ScrollView {
                Layout.fillWidth: true; Layout.preferredHeight: 86; clip: true
                MTextArea { id: notes; text: edit.existing ? store.field(win.item.uid,"notes") : ""; placeholderText: "Optional" }
            }
            RowLayout {
                Gap {}
                Button { text: "Cancel"; onClicked: win.go("view") }
                Primary { objectName: "save"; text: "Save login"; enabled: name.text.trim().length && pass.length; onClicked: {
                    const r = store.run("save",{uid: edit.existing ? win.item.uid : "",title:name.text,user:login.text,password:pass.text,url:address.text,notes:notes.text})
                    if (r.ok) { win.query = ""; win.uid = r.uid; win.go("view") }
                } }
            }
        }
    }
    Component {
        id: remove
        ColumnLayout {
            spacing: 18
            Heading { text: "Delete this login?" }
            Hint { text: win.item.title + " will move to the KDBX recycle bin. Use a compatible KeePass client to recover it." }
            RowLayout {
                Back {}
                Button { text: "Delete login"; variant: "destructive"; onClicked: if (store.run("delete",{uid:win.item.uid}).ok) win.first() }
            }
        }
    }
    Component {
        id: review
        ColumnLayout {
            spacing: 20
            Heading { text: "Review browser import" }
            Hint { text: "Chrome, Edge, Brave, Firefox and Safari CSV exports are read locally. Entries with different passwords are kept separately." }
            Rule {}
            Heading { text: win.preview.count + " new logins" }
            Hint { text: win.preview.duplicate + " identical entries ignored   /   " + win.preview.skipped + " invalid rows skipped" }
            Rule {}
            Hint { text: "Browser CSV files contain readable passwords. Check your imported logins, then remove the export and any extra copies." }
            RowLayout {
                Back {}
                Primary { text: "Import logins"; enabled: win.preview.count > 0; onClicked: if (store.run("import",{}).ok) win.first() }
            }
        }
    }
    Component {
        id: qr
        ColumnLayout {
            id: qrPage
            property bool showCode: false
            spacing: 12
            Heading { text: "Transfer password" }
            Hint { text: "Open Receive.html on your phone. Scan this encrypted QR or paste its text, then enter the separate code. Finish within 2 minutes." }
            Item {
                Layout.preferredHeight: Math.min(335,win.height-330)
                Layout.fillWidth: true
                Image {
                    anchors.centerIn: parent
                    height: parent.height; width: height; cache: false; smooth: false
                    source: qrPage.showCode ? "" : (win.share.image || "")
                }
                Column {
                    visible: qrPage.showCode
                    anchors.centerIn: parent; spacing: 12
                    Caption { text: "Private transfer code" }
                    Label { text: qrPage.showCode ? (win.share.code || "") : ""; font.family: "Consolas"; font.pixelSize: 23 }
                }
            }
            RowLayout {
                Layout.alignment: Qt.AlignHCenter
                Button { text: "Done"; onClicked: win.go("view") }
                Primary { text: qrPage.showCode ? "Show QR" : "Show separate code"; onClicked: qrPage.showCode = !qrPage.showCode }
            }
            Hint { text: "Keep the code private. Anyone with both parts can recover the password, even later."; font.pixelSize: 13 }
            Connections { target: store; function onInactive() { qrPage.showCode = false } }
        }
    }
    Component {
        id: sync
        ColumnLayout {
            spacing: 16
            Heading { text: "Android sync" }
            Hint { text: "Exchange one encrypted Stillkey.kdbx file. Use a folder already mirrored to your phone, or a USB drive accessible to both devices." }
            Rule {}
            Caption { text: "1    Choose an empty exchange folder" }
            Hint { text: "The first sync writes a copy. Open it on Android with a compatible KDBX 4 client such as Keepass2Android." }
            Caption { text: "2    Close the phone database before syncing" }
            Hint { text: "Wait for file transfer to finish. Choose the same folder again. A change on either side is applied to the other. Conflicts stop sync." }
            Caption { text: "Master password for incoming changes" }
            Secret { id: verify; placeholderText: "Optional when sending to phone" }
            RowLayout {
                Back {}
                Primary { text: "Choose folder and sync"; onClicked: folders.open() }
            }
            Connections {
                target: folders
                function onAccepted() {
                    const p = verify.text
                    verify.clear()
                    if (store.run("sync",{path:folders.selectedFolder.toString(),password:p}).ok) win.first()
                }
            }
        }
    }
    Component {
        id: physical
        ColumnLayout {
            id: usb
            spacing: 13
            property var drives: []
            property var selected: drives[driveBox.currentIndex - 1] || null
            property bool working: false
            function refresh() {
                confirmErase.checked = false
                authorize.clear()
                const result = store.run("scanUsb", {})
                drives = result.drives || []
                driveBox.currentIndex = 0
            }
            Component.onCompleted: if (!store.paired) refresh()
            RowLayout {
                Heading { text: store.paired ? "Physical key" : "Create physical key" }
                Button { text: "Back"; variant: "ghost"; enabled: !usb.working; onClicked: win.go("settings") }
            }
            Caption { text: store.vaultName; Layout.fillWidth: true; color: win.pine }
            Hint { text: "Insert the paired drive to unlock this vault under your Windows account. Removing it locks a USB session. After a manual lock, reconnect the drive." }
            Hint { text: "Keep your master password. A flash drive can be copied. Protect it like a spare key." }
            Rule {}
            ColumnLayout {
                visible: store.paired
                spacing: 14
                Hint { text: "Removing the pairing disables USB unlock on this PC. Your passwords and the USB drive stay intact." }
                MCheckbox { id: confirmRemove; text: "Disable this key for this vault"; objectName: "confirmRemove" }
                Button {
                    objectName: "removeKey"
                    text: "Remove pairing"
                    variant: "destructive"
                    enabled: confirmRemove.checked
                    onClicked: if (store.run("revokeUsb",{}).ok) win.go("settings")
                }
            }
            ColumnLayout {
                visible: !store.paired
                spacing: 10
                Caption { text: "Removable USB volume" }
                RowLayout {
                    MComboBox {
                        id: driveBox
                        objectName: "drives"
                        editable: false
                        enabled: !usb.working && usb.drives.length > 0
                        Layout.fillWidth: true
                        Layout.minimumWidth: 0
                        model: [usb.drives.length ? "Select a USB drive" : "No available USB drives"].concat(usb.drives.map(d => d.title))
                        onCurrentIndexChanged: {
                            confirmErase.checked = false
                            authorize.clear()
                        }
                    }
                    Button { text: "Refresh"; enabled: !usb.working; onClicked: usb.refresh() }
                }
                Hint {
                    color: win.dark ? "#ffb59d" : "#973b24"
                    text: "Formatting erases all data on the selected volume. Back up your files first. Keep the drive connected until the key is ready."
                }
                Hint { visible: !!usb.selected; text: usb.selected ? usb.selected.title : ""; color: win.ink }
                MCheckbox {
                    id: confirmErase
                    objectName: "confirmErase"
                    enabled: !!usb.selected && !usb.working
                    text: usb.selected ? "Erase all files on " + usb.selected.letter + ":" : "I understand that all files will be erased"
                }
                Secret { id: authorize; objectName: "authorize"; placeholderText: "Confirm your master password"; enabled: !!usb.selected && !usb.working }
                Hint { text: "Verify the drive in Windows, select Start, then close the Format window when finished. Stillkey will write and verify the key." }
                Button {
                    objectName: "formatKey"
                    text: usb.working ? "Waiting for Windows…" : "Format and create key"
                    enabled: !!usb.selected && confirmErase.checked && authorize.length && !usb.working
                    variant: "destructive"
                    onClicked: {
                        usb.working = true
                        const args = {choice:usb.selected.id, password:authorize.text, confirmed:confirmErase.checked}
                        authorize.clear()
                        const result = store.run("pairUsb",args)
                        if (!store.opened || !usb) return
                        usb.working = false
                        if (result.ok) win.go("settings")
                        else usb.refresh()
                    }
                }
            }
        }
    }
    Component {
        id: settings
        ColumnLayout {
            spacing: 12
            RowLayout { Heading { text: "Vault settings" } Back {} }
            RowLayout {
                Caption { text: "Appearance" }
                Gap {}
                ThemePicker {}
            }
            Rule {}
            RowLayout {
                ColumnLayout {
                    Layout.fillWidth: true
                    Caption { text: "Physical key" }
                    Hint { text: store.paired ? "USB unlock enabled" : "Unlock with a USB flash drive." }
                }
                Button {
                    objectName: "physical"
                    text: store.paired ? "Manage key" : "Create physical key"
                    onClicked: win.go("usb")
                }
            }
            Rule {}
            Hint { text: store.location }
            Hint { text: "Locks on minimize or after 3 minutes idle. Copies clear after 20 seconds." }
            Button { text: "Save encrypted backup"; onClicked: backup.open() }
            Rule {}
            Heading { text: "Change master password"; font.pixelSize: 21 }
            Hint { text: (store.paired ? "Changing the password revokes the USB key. " : "") + "External backups still require the previous password. Sync phone changes first." }
            Secret { id: current; placeholderText: "Current password" }
            Secret { id: replacement; placeholderText: "New password · 16 characters minimum" }
            Secret { id: confirmation; placeholderText: "Repeat new password" }
            Primary {
                text: "Change password and lock"
                enabled: current.length && replacement.length && confirmation.length
                onClicked: store.run("rekey",{current:current.text,password:replacement.text,repeat:confirmation.text})
            }
        }
    }

    FileDialog {
        id: files
        nameFilters: store.opened ? ["Browser exports (*.csv)"] : ["Encrypted vaults (*.kdbx)"]
        onAccepted: {
            if (!store.opened) { win.restorePath = selectedFile.toString(); return }
            const result = store.run("preview",{path:selectedFile.toString()})
            if (result.ok) { win.preview = result; win.go("import") }
        }
        onVisibleChanged: if (visible) title = store.opened ? "Import browser CSV" : "Restore Stillkey backup"
    }
    FolderDialog { id: folders; title: "Select the Android exchange folder" }
    FileDialog {
        id: backup
        fileMode: FileDialog.SaveFile
        defaultSuffix: "kdbx"
        nameFilters: ["Encrypted vaults (*.kdbx)"]
        onAccepted: store.run("backup",{path:selectedFile.toString()})
    }
    Rectangle {
        id: toast
        z: 50
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.bottom: parent.bottom; anchors.bottomMargin: 18
        visible: false
        radius: 10
        width: Math.min(win.width-60, message.implicitWidth+40)
        height: message.contentHeight+26
        property bool failed: false
        color: failed ? (win.dark ? "#903f34" : "#8e3829") : (win.dark ? "#1b5649" : "#103e39")
        border.color: win.dark ? (failed ? "#d77d6e" : "#428477") : "transparent"
        function show(msg,error) { message.text = msg; failed = error; visible = true; dismiss.restart() }
        function hide() { visible = false; message.text = ""; dismiss.stop() }
        Label { id: message; width: parent.width-40; anchors.centerIn: parent; color: "white"; wrapMode: Text.Wrap }
        Timer { id: dismiss; interval: 5500; onTriggered: toast.hide() }
        MouseArea { anchors.fill: parent; onClicked: toast.hide() }
    }
}
