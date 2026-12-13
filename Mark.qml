import QtQuick

Item {
    id: face
    property color ink: "#0d3d37"
    property real lift: 0
    implicitWidth: 40
    implicitHeight: width
    Rectangle {
        anchors.centerIn: parent
        radius: width/2
        width: parent.width * 0.39
        height: parent.height * 0.48
        anchors.verticalCenterOffset: -parent.height * (0.086 + face.lift * 0.095)
        color: "transparent"
        border.width: Math.max(2, parent.width * 0.065)
        border.color: face.ink
    }
    Rectangle {
        width: parent.width * 0.57
        height: parent.height * 0.4
        radius: width * 0.2
        color: face.ink
        anchors.centerIn: parent
        anchors.verticalCenterOffset: parent.height * 0.12
        Rectangle {
            anchors.centerIn: parent
            width: parent.width * 0.12
            height: parent.height * 0.49
            radius: width
            color: "#78e4c2"
        }
    }
}
