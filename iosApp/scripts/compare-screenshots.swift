// Compares the iOS Simulator screenshots (screenshots.sh) with the JVM harness's
// (`./gradlew :app:ui:screenshots`). Run from the repository root:
//
//   swift iosApp/scripts/compare-screenshots.swift [jvm-dir] [ios-dir] [out-dir]
//
// Defaults: app/ui/build/screenshots, iosApp/build/screenshots, iosApp/build/screenshot-diff.
//
// Compare against JVM renders at the phone's density (`TT_SHOT_DENSITY=3 ./gradlew
// :app:ui:screenshots`, which writes <name>@3x.png): those are used when present, else
// <name>.png. At 2x, text line heights round to different pixels than at 3x, and rows drift a
// pixel or two apart down a screen; at 3x the two match to well under 1%.
//
// For each shot in <jvm-dir>/shots.csv: the iOS screenshot is cropped to where the app drew the
// shot (top-left, its size in points, scaled down if wider than the screen), resampled to the
// JVM image's size, and compared pixel by pixel, leaving out the status bar (top 54 pt) and the
// home indicator (bottom 34 pt), which are system chrome. A pixel "differs" when a colour
// channel is off by more than 40 of 255. Text is laid out at 3x on the phone and 2x here, so
// glyphs land a pixel or two apart and the full-size percentage is noisy; the report is sorted by
// the coarse percentage, the same comparison on both images averaged down 4x, which ignores that
// and still catches layout, colour and missing content.
//
// Writes <out-dir>/report.csv (worst first) and, per shot, <name>.png: JVM | iOS | differences
// (red) over a dimmed JVM image.

import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let args = CommandLine.arguments
let jvmDir = URL(fileURLWithPath: args.count > 1 ? args[1] : "app/ui/build/screenshots")
let iosDir = URL(fileURLWithPath: args.count > 2 ? args[2] : "iosApp/build/screenshots")
let outDir = URL(fileURLWithPath: args.count > 3 ? args[3] : "iosApp/build/screenshot-diff")
try! FileManager.default.createDirectory(at: outDir, withIntermediateDirectories: true)

/// Simulator screenshots are in device pixels; every current iPhone simulator is 3x.
let deviceScale = Double(ProcessInfo.processInfo.environment["TT_DEVICE_SCALE"] ?? "3")!
let statusBarPt = 54.0
let homeIndicatorPt = 34.0
let threshold = 40

let srgb = CGColorSpace(name: CGColorSpace.sRGB)!

func load(_ url: URL) -> CGImage? {
    guard let src = CGImageSourceCreateWithURL(url as CFURL, nil) else { return nil }
    return CGImageSourceCreateImageAtIndex(src, 0, nil)
}

/// [image]'s [crop] (pixels, top-left origin) drawn into a w x h sRGB RGBA buffer.
func pixels(_ image: CGImage, crop: CGRect? = nil, w: Int, h: Int) -> [UInt8] {
    var buf = [UInt8](repeating: 0, count: w * h * 4)
    buf.withUnsafeMutableBytes { raw in
        let ctx = CGContext(
            data: raw.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
            space: srgb, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        )!
        ctx.interpolationQuality = .high
        let source = crop.flatMap { image.cropping(to: $0) } ?? image
        ctx.draw(source, in: CGRect(x: 0, y: 0, width: w, height: h))
    }
    return buf
}

func writePNG(_ buf: [UInt8], w: Int, h: Int, to url: URL) {
    var copy = buf
    copy.withUnsafeMutableBytes { raw in
        let ctx = CGContext(
            data: raw.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
            space: srgb, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        )!
        let image = ctx.makeImage()!
        let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
        CGImageDestinationAddImage(dest, image, nil)
        CGImageDestinationFinalize(dest)
    }
}

struct Row { let name: String; let percent: Double; var coarse: Double = 100; let mean: Double; let note: String }
var rows: [Row] = []

let manifest = try! String(contentsOf: jvmDir.appendingPathComponent("shots.csv"), encoding: .utf8)
for line in manifest.split(separator: "\n").dropFirst() {
    let f = line.split(separator: ",").map(String.init)
    let (name, widthDp, heightDp) = (f[0], Double(f[1])!, Double(f[2])!)
    let atScale = "\(name)@\(String(format: "%g", deviceScale))x.png"
    guard let jvm = load(jvmDir.appendingPathComponent(atScale)) ?? load(jvmDir.appendingPathComponent("\(name).png")) else {
        rows.append(Row(name: name, percent: 100, mean: 255, note: "no JVM screenshot")); continue
    }
    guard let ios = load(iosDir.appendingPathComponent("\(name).png")) else {
        rows.append(Row(name: name, percent: 100, mean: 255, note: "no iOS screenshot")); continue
    }
    let screenWpt = Double(ios.width) / deviceScale
    let screenHpt = Double(ios.height) / deviceScale
    let scale = min(1.0, screenWpt / widthDp)
    let crop = CGRect(
        x: 0, y: 0,
        width: min(Double(ios.width), widthDp * scale * deviceScale),
        height: min(Double(ios.height), heightDp * scale * deviceScale)
    )
    let (w, h) = (jvm.width, jvm.height)
    let a = pixels(jvm, w: w, h: h)
    let b = pixels(ios, crop: crop, w: w, h: h)

    // Rows of the JVM image that sit under the status bar or the home indicator on the phone.
    let ptPerRow = heightDp * scale / Double(h)
    var diff = [UInt8](repeating: 0, count: w * h * 4)
    var compared = 0, differing = 0, total = 0
    for y in 0..<h {
        let pt = Double(y) * ptPerRow
        let masked = pt < statusBarPt || pt > screenHpt - homeIndicatorPt
        for x in 0..<w {
            let i = (y * w + x) * 4
            let d = max(abs(Int(a[i]) - Int(b[i])), abs(Int(a[i + 1]) - Int(b[i + 1])), abs(Int(a[i + 2]) - Int(b[i + 2])))
            // Dimmed JVM image underneath; differing pixels in red, masked bands in blue.
            diff[i] = a[i] / 4; diff[i + 1] = a[i + 1] / 4; diff[i + 2] = a[i + 2] / 4; diff[i + 3] = 255
            if masked { diff[i + 2] = max(diff[i + 2], 60); continue }
            compared += 1
            total += d
            if d > threshold { differing += 1; diff[i] = 255; diff[i + 1] = 0; diff[i + 2] = 0 }
        }
    }
    let percent = compared == 0 ? 0 : 100.0 * Double(differing) / Double(compared)
    let mean = compared == 0 ? 0 : Double(total) / Double(compared)

    // Coarse: both images averaged down 4x, so glyphs laid out a pixel apart (text is laid out
    // at 3x on the phone and 2x here) no longer count; layout, colour and missing content do.
    let (cw, ch) = (max(1, w / 4), max(1, h / 4))
    let ca = pixels(jvm, w: cw, h: ch)
    let cb = pixels(ios, crop: crop, w: cw, h: ch)
    var coarseCompared = 0, coarseDiffering = 0
    let ptPerCoarseRow = heightDp * scale / Double(ch)
    for y in 0..<ch {
        let pt = Double(y) * ptPerCoarseRow
        if pt < statusBarPt || pt > screenHpt - homeIndicatorPt { continue }
        for x in 0..<cw {
            let i = (y * cw + x) * 4
            let d = max(abs(Int(ca[i]) - Int(cb[i])), abs(Int(ca[i + 1]) - Int(cb[i + 1])), abs(Int(ca[i + 2]) - Int(cb[i + 2])))
            coarseCompared += 1
            if d > threshold { coarseDiffering += 1 }
        }
    }
    let coarse = coarseCompared == 0 ? 0 : 100.0 * Double(coarseDiffering) / Double(coarseCompared)
    rows.append(Row(name: name, percent: percent, coarse: coarse, mean: mean, note: scale < 1 ? "scaled \(String(format: "%.2f", scale))" : ""))

    // Side by side: JVM | iOS | differences.
    let gap = 8
    let sw = w * 3 + gap * 2
    var side = [UInt8](repeating: 128, count: sw * h * 4)
    for y in 0..<h {
        for (k, src) in [a, b, diff].enumerated() {
            let dx = k * (w + gap)
            for x in 0..<w {
                let i = (y * w + x) * 4, j = (y * sw + dx + x) * 4
                side[j] = src[i]; side[j + 1] = src[i + 1]; side[j + 2] = src[i + 2]; side[j + 3] = 255
            }
        }
    }
    writePNG(side, w: sw, h: h, to: outDir.appendingPathComponent("\(name).png"))
}

rows.sort { $0.coarse > $1.coarse }
var csv = "name,coarse_percent_differing,percent_differing,mean_channel_diff,note\n"
for r in rows { csv += "\(r.name),\(String(format: "%.3f", r.coarse)),\(String(format: "%.3f", r.percent)),\(String(format: "%.2f", r.mean)),\(r.note)\n" }
try! csv.write(to: outDir.appendingPathComponent("report.csv"), atomically: true, encoding: .utf8)
print(csv.split(separator: "\n").prefix(25).joined(separator: "\n"))
print("... \(rows.count) shots; report: \(outDir.path)/report.csv")
