import Foundation
import Photos
import UIKit

/// Export paths for finished episodes. V0.1.0: Photos library save + iOS share sheet
/// (Files, YouTube app, AirDrop). Direct YouTube Data API upload (OAuth) is not implemented yet,
/// and JARVIS never publishes anything automatically.
enum YouTubeExporter {
    static let directUploadStatus = "Not yet implemented – export to Photos or share to the YouTube app."

    static func saveToPhotos(_ episode: Episode) async throws {
        let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard status == .authorized || status == .limited else {
            throw NSError(domain: "JARVIS", code: 2, userInfo: [NSLocalizedDescriptionKey: "Photos access was not granted."])
        }
        try await PHPhotoLibrary.shared().performChanges {
            PHAssetCreationRequest.creationRequestForAssetFromVideo(atFileURL: episode.videoURL)
            if let img = UIImage(contentsOfFile: episode.thumbnailURL.path) { PHAssetCreationRequest.creationRequestForAsset(from: img) }
        }
    }

    /// Plain-text upload sheet: title, description and chapters ready to paste into YouTube.
    static func uploadSheet(_ e: Episode) -> URL {
        let text = """
        TITLE:
        \(e.title)

        ALTERNATE TITLES:
        \(e.alternateTitles.map { "- \($0)" }.joined(separator: "\n"))

        DESCRIPTION:
        \(e.description)
        """
        let u = FileManager.default.temporaryDirectory.appendingPathComponent("\(e.videoURL.deletingPathExtension().lastPathComponent)-upload.txt")
        try? text.write(to: u, atomically: true, encoding: .utf8)
        return u
    }
}
