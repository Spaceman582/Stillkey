import QtQuick

Item {
    id: dial
    implicitWidth: 300
    implicitHeight: width
    property bool motion: true
    readonly property int duration: 1320
    property real elapsed: duration
    readonly property real intro: ease(0, 320)
    readonly property real caption: ease(180, 400)
    readonly property real turn: -112 + 142 * smooth(90, 570) - 30 * smooth(720, 245)
    readonly property real lift: 1 - smooth(946, 95)
    readonly property real pulse: ease(1010, 310)

    // One finite timeline keeps the pointer, latch and expanding ring in sync.
    function phase(start, length) {
        return Math.max(0, Math.min(1, (elapsed - start) / length))
    }
    function ease(start, length) {
        const t = 1 - phase(start, length)
        return 1 - t * t * t
    }
    function smooth(start, length) {
        const t = phase(start, length)
        return t * t * (3 - 2 * t)
    }
    NumberAnimation {
        id: arrival
        target: dial
        property: "elapsed"
        from: 0
        to: dial.duration
        duration: dial.duration
    }
    Component.onCompleted: if (motion) arrival.start()
    onMotionChanged: if (!motion && arrival.running) arrival.complete()

    Repeater {
        model: [1.32, 1.12, 1, .77, .70, .52]
        Rectangle {
            required property real modelData
            required property int index
            width: dial.width * modelData
            height: width
            anchors.centerIn: parent
            radius: width/2
            color: modelData === .70 ? "#144d46" : "transparent"
            border.color: modelData > 1 ? "#1c514b" : "#35756b"
            opacity: dial.ease((5 - index) * 47, 430)
            scale: .80 + .20 * opacity
        }
    }

    Item {
        anchors.fill: parent
        rotation: dial.turn
        opacity: dial.ease(45, 320)
        scale: .90 + .10 * dial.ease(45, 465)
        Repeater {
            model: 72
            Item {
                required property int index
                anchors.fill: parent
                rotation: index * 5
                Rectangle {
                    anchors.horizontalCenter: parent.horizontalCenter
                    y: parent.height * .035
                    width: index % 6 === 0 ? 3 : 1
                    height: parent.height * (index % 6 === 0 ? .063 : .027)
                    color: index % 6 === 0 ? "#8deacc" : "#549589"
                    radius: 2
                    antialiasing: true
                }
            }
        }
        Rectangle {
            width: 10; height: width; radius: 5; color: "#8df1c8"
            anchors.centerIn: parent
            anchors.verticalCenterOffset: -dial.height * .32
            Rectangle {
                anchors.centerIn: parent
                width: 24; height: 24; radius: 12
                color: "#8df1c8"
                opacity: .20 * (1 - dial.pulse)
            }
        }
    }
    Rectangle {
        anchors.centerIn: parent
        width: parent.width * .45
        height: width
        radius: width/2
        opacity: dial.intro
        scale: .78 + .22 * dial.ease(0, 390) - .035 * Math.sin(Math.PI * dial.phase(975, 190))
        gradient: Gradient {
            GradientStop { position: 0; color: "#acffde" }
            GradientStop { position: 1; color: "#56cea9" }
        }
        Mark {
            anchors.fill: parent
            anchors.margins: parent.width * .105
            lift: dial.lift
        }
    }
    Rectangle {
        anchors.centerIn: parent
        width: parent.width * .45
        height: width
        radius: width/2
        color: "transparent"
        border.color: "#acffde"
        border.width: 1.5
        scale: 1 + .68 * dial.pulse
        opacity: .66 * dial.smooth(995, 50) * (1 - dial.phase(1030, 290))
    }
}
