// Makes the iOS app icon from the Android one, so the two never drift apart and nothing is
// redrawn: the pixel train front in androidApp/src/main/res/drawable/ic_launcher_foreground.xml
// (rectangles in a 108 x 108 viewport), on the Night screen colour from
// androidApp/src/main/res/values/colors.xml, cropped to the 72 x 72 middle that Android's
// adaptive icon mask shows.
//
//   swift iosApp/scripts/make-app-icon.swift    (from the repository root)
//
// Writes iosApp/iosApp/Assets.xcassets/AppIcon.appiconset/AppIcon-1024.png.

import AppKit
import Foundation

let root = URL(fileURLWithPath: FileManager.default.currentDirectoryPath)
let vectorURL = root.appendingPathComponent("androidApp/src/main/res/drawable/ic_launcher_foreground.xml")
let colorsURL = root.appendingPathComponent("androidApp/src/main/res/values/colors.xml")
let outURL = root.appendingPathComponent("iosApp/iosApp/Assets.xcassets/AppIcon.appiconset/AppIcon-1024.png")

let size = 1024
let viewportOrigin = 18.0 // the adaptive icon's visible 72 x 72 starts 18 units in
let viewportSize = 72.0

func color(hex: String) -> (UInt8, UInt8, UInt8) {
    var s = hex.trimmingCharacters(in: CharacterSet(charactersIn: "#"))
    if s.count == 8 { s = String(s.dropFirst(2)) } // AARRGGBB: the icon is opaque
    let v = UInt32(s, radix: 16)!
    return (UInt8((v >> 16) & 0xFF), UInt8((v >> 8) & 0xFF), UInt8(v & 0xFF))
}

func attribute(_ name: String, in text: String) -> [String] {
    let regex = try! NSRegularExpression(pattern: "\(name)=\"([^\"]+)\"")
    return regex.matches(in: text, range: NSRange(text.startIndex..., in: text)).map {
        String(text[Range($0.range(at: 1), in: text)!])
    }
}

/// The rectangles of one path: "Mx,yhWvHh-Wz" segments, as the Android vector writes them.
func rects(pathData: String) -> [(Double, Double, Double, Double)] {
    var out: [(Double, Double, Double, Double)] = []
    let regex = try! NSRegularExpression(pattern: "M([0-9.]+),([0-9.]+)h([0-9.]+)v([0-9.]+)h-[0-9.]+z")
    let matches = regex.matches(in: pathData, range: NSRange(pathData.startIndex..., in: pathData))
    for m in matches {
        let n = (1...4).map { Double(pathData[Range(m.range(at: $0), in: pathData)!])! }
        out.append((n[0], n[1], n[2], n[3]))
    }
    // Every command must be a rectangle, or the icon would silently lose pixels.
    let commands = pathData.filter { $0 == "M" }.count
    precondition(commands == out.count, "unexpected path data: \(pathData)")
    return out
}

let vector = try! String(contentsOf: vectorURL, encoding: .utf8)
let colorsXML = try! String(contentsOf: colorsURL, encoding: .utf8)
let screenHex = try! NSRegularExpression(pattern: "<color name=\"screen\">([^<]+)</color>")
    .firstMatch(in: colorsXML, range: NSRange(colorsXML.startIndex..., in: colorsXML))
    .map { String(colorsXML[Range($0.range(at: 1), in: colorsXML)!]) }!

let fills = attribute("android:fillColor", in: vector)
let paths = attribute("android:pathData", in: vector)
precondition(fills.count == paths.count && !fills.isEmpty)

var pixels = [UInt8](repeating: 0, count: size * size * 3)
func fill(_ x0: Int, _ y0: Int, _ x1: Int, _ y1: Int, _ c: (UInt8, UInt8, UInt8)) {
    for y in max(0, y0)..<min(size, y1) {
        for x in max(0, x0)..<min(size, x1) {
            let i = (y * size + x) * 3
            pixels[i] = c.0; pixels[i + 1] = c.1; pixels[i + 2] = c.2
        }
    }
}
/// Viewport units to pixels, rounded so neighbouring rectangles share edges exactly.
func px(_ v: Double) -> Int { Int(((v - viewportOrigin) * Double(size) / viewportSize).rounded()) }

fill(0, 0, size, size, color(hex: screenHex))
for (fillColor, pathData) in zip(fills, paths) {
    let c = color(hex: fillColor)
    for (x, y, w, h) in rects(pathData: pathData) {
        fill(px(x), px(y), px(x + w), px(y + h), c)
    }
}

// RGB with no alpha channel: App Store icons must be opaque.
let rep = NSBitmapImageRep(
    bitmapDataPlanes: nil, pixelsWide: size, pixelsHigh: size, bitsPerSample: 8, samplesPerPixel: 3,
    hasAlpha: false, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: size * 3, bitsPerPixel: 24
)!
pixels.withUnsafeBufferPointer { memcpy(rep.bitmapData!, $0.baseAddress!, pixels.count) }
try! rep.representation(using: .png, properties: [:])!.write(to: outURL)
print("wrote \(outURL.path)")
