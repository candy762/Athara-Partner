//! Picture pipeline for `PUT /v1/me/photo/{kind}`: decode, fix EXIF rotation, flatten/convert, downscale, re-encode.
//! Re-encoding drops all metadata (EXIF/GPS), like the Python (Pillow) version.

use std::io::Cursor;

use image::codecs::jpeg::JpegEncoder;
use image::codecs::png::{CompressionType, FilterType as PngFilter, PngEncoder};
use image::imageops::FilterType;
use image::{DynamicImage, ExtendedColorType, ImageDecoder, ImageEncoder, ImageReader, Rgb, RgbImage};
#[cfg(feature = "heif")]
use image::RgbaImage;

/// Same guard as Pillow's `MAX_IMAGE_PIXELS` in the Python service.
const MAX_PIXELS: u64 = 40_000_000;
const JPEG_QUALITY: u8 = 88;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Column {
    Photo,
    Cover,
    Logo,
    Label,
}

#[derive(Debug, Clone, Copy)]
pub struct Kind {
    pub name: &'static str,
    /// DB column holding the version tag; None for pictures that never change (posts, showcase).
    pub column: Option<Column>,
    pub max_side: u32,
    /// Logo/label are PNG (transparent background kept); the rest are JPEG.
    pub png: bool,
}

pub fn kind(name: &str) -> Option<Kind> {
    Some(match name {
        "profile" => Kind { name: "profile", column: Some(Column::Photo), max_side: 1024, png: false },
        "cover" => Kind { name: "cover", column: Some(Column::Cover), max_side: 2048, png: false },
        "logo" => Kind { name: "logo", column: Some(Column::Logo), max_side: 1024, png: true },
        "label" => Kind { name: "label", column: Some(Column::Label), max_side: 1600, png: true },
        _ => return None,
    })
}

/// Orientation tag (1..=8) of a JPEG's EXIF block; 1 when absent or unreadable.
pub fn jpeg_orientation(data: &[u8]) -> u8 {
    fn tiff_orientation(t: &[u8]) -> Option<u8> {
        let le = match t.get(0..2)? {
            b"II" => true,
            b"MM" => false,
            _ => return None,
        };
        let r16 = |o: usize| -> Option<u16> {
            let b = t.get(o..o + 2)?;
            Some(if le { u16::from_le_bytes([b[0], b[1]]) } else { u16::from_be_bytes([b[0], b[1]]) })
        };
        let r32 = |o: usize| -> Option<u32> {
            let b = t.get(o..o + 4)?;
            Some(if le { u32::from_le_bytes([b[0], b[1], b[2], b[3]]) } else { u32::from_be_bytes([b[0], b[1], b[2], b[3]]) })
        };
        let ifd = r32(4)? as usize;
        let n = r16(ifd)? as usize;
        for k in 0..n {
            let e = ifd + 2 + k * 12;
            if r16(e)? == 0x0112 {
                let v = r16(e + 8)?;
                return if (1..=8).contains(&v) { Some(v as u8) } else { None };
            }
        }
        None
    }

    if data.len() < 4 || data[0] != 0xFF || data[1] != 0xD8 {
        return 1;
    }
    let mut i = 2;
    while i + 4 <= data.len() {
        if data[i] != 0xFF {
            return 1;
        }
        let marker = data[i + 1];
        if marker == 0xFF {
            i += 1;
            continue;
        }
        if marker == 0xD9 || marker == 0xDA {
            return 1;
        }
        if (0xD0..=0xD7).contains(&marker) || marker == 0x01 {
            i += 2;
            continue;
        }
        let len = u16::from_be_bytes([data[i + 2], data[i + 3]]) as usize;
        if len < 2 || i + 2 + len > data.len() {
            return 1;
        }
        if marker == 0xE1 {
            let seg = &data[i + 4..i + 2 + len];
            if seg.starts_with(b"Exif\0\0") {
                return tiff_orientation(&seg[6..]).unwrap_or(1);
            }
        }
        i += 2 + len;
    }
    1
}

fn apply_orientation(img: DynamicImage, orientation: u8) -> DynamicImage {
    match orientation {
        2 => img.fliph(),
        3 => img.rotate180(),
        4 => img.flipv(),
        5 => img.rotate90().fliph(),
        6 => img.rotate90(),
        7 => img.rotate270().fliph(),
        8 => img.rotate270(),
        _ => img,
    }
}

fn flatten_on_white(img: &DynamicImage) -> RgbImage {
    let rgba = img.to_rgba8();
    let (w, h) = rgba.dimensions();
    let mut out = RgbImage::new(w, h);
    for (x, y, p) in rgba.enumerate_pixels() {
        let a = p[3] as u32;
        let f = |c: u8| ((c as u32 * a + 255 * (255 - a) + 127) / 255) as u8;
        out.put_pixel(x, y, Rgb([f(p[0]), f(p[1]), f(p[2])]));
    }
    out
}

/// ISO-BMFF `ftyp` brands used by HEIC/HEIF and AVIF files (e.g. iPhone photos).
pub fn is_heif(raw: &[u8]) -> bool {
    raw.len() >= 12
        && &raw[4..8] == b"ftyp"
        && matches!(
            &raw[8..12],
            b"heic" | b"heix" | b"heim" | b"heis" | b"hevc" | b"hevx" | b"hevm" | b"hevs" | b"mif1" | b"msf1" | b"avif" | b"avis"
        )
}

/// HEIC/AVIF decoding through libheif (cargo feature `heif`). libheif applies the file's rotation/mirroring itself.
#[cfg(feature = "heif")]
fn decode_heif(raw: &[u8]) -> Result<DynamicImage, ()> {
    use libheif_rs::{ColorSpace, HeifContext, LibHeif, RgbChroma};

    let ctx = HeifContext::read_from_bytes(raw).map_err(|_| ())?;
    let handle = ctx.primary_image_handle().map_err(|_| ())?;
    let (w, h) = (handle.width(), handle.height());
    if w == 0 || h == 0 || (w as u64) * (h as u64) > MAX_PIXELS {
        return Err(());
    }
    let decoded = LibHeif::new().decode(&handle, ColorSpace::Rgb(RgbChroma::Rgba), None).map_err(|_| ())?;
    let planes = decoded.planes();
    let plane = planes.interleaved.ok_or(())?;
    let (w, h) = (plane.width as usize, plane.height as usize);
    let mut buf = Vec::with_capacity(w * h * 4);
    for row in 0..h {
        let start = row * plane.stride;
        buf.extend_from_slice(plane.data.get(start..start + w * 4).ok_or(())?);
    }
    RgbaImage::from_raw(w as u32, h as u32, buf).map(DynamicImage::ImageRgba8).ok_or(())
}

/// Without the `heif` feature HEIC/AVIF uploads are rejected as invalid images.
#[cfg(not(feature = "heif"))]
fn decode_heif(_raw: &[u8]) -> Result<DynamicImage, ()> {
    Err(())
}

/// CPU-bound: call from `spawn_blocking`. Any failure means "not a usable image".
pub fn process(raw: &[u8], kind: &Kind) -> Result<Vec<u8>, ()> {
    let img = if is_heif(raw) {
        decode_heif(raw)?
    } else {
        let orientation = jpeg_orientation(raw);
        let decoder = ImageReader::new(Cursor::new(raw))
            .with_guessed_format()
            .map_err(|_| ())?
            .into_decoder()
            .map_err(|_| ())?;
        let (w, h) = decoder.dimensions();
        if w == 0 || h == 0 || (w as u64) * (h as u64) > MAX_PIXELS {
            return Err(());
        }
        apply_orientation(DynamicImage::from_decoder(decoder).map_err(|_| ())?, orientation)
    };

    let img = if kind.png {
        DynamicImage::ImageRgba8(img.to_rgba8())
    } else if img.color().has_alpha() {
        DynamicImage::ImageRgb8(flatten_on_white(&img))
    } else {
        DynamicImage::ImageRgb8(img.to_rgb8())
    };
    // Downscale only (Pillow's thumbnail never enlarges).
    let img = if img.width() > kind.max_side || img.height() > kind.max_side {
        img.resize(kind.max_side, kind.max_side, FilterType::Lanczos3)
    } else {
        img
    };

    let mut out = Vec::new();
    if kind.png {
        let rgba = img.to_rgba8();
        PngEncoder::new_with_quality(&mut out, CompressionType::Best, PngFilter::Adaptive)
            .write_image(rgba.as_raw(), rgba.width(), rgba.height(), ExtendedColorType::Rgba8)
            .map_err(|_| ())?;
    } else {
        let rgb = img.to_rgb8();
        JpegEncoder::new_with_quality(&mut out, JPEG_QUALITY)
            .write_image(rgb.as_raw(), rgb.width(), rgb.height(), ExtendedColorType::Rgb8)
            .map_err(|_| ())?;
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use image::{ImageFormat, Rgba, RgbaImage};

    fn png_bytes(w: u32, h: u32, px: Rgba<u8>) -> Vec<u8> {
        let img = RgbaImage::from_pixel(w, h, px);
        let mut buf = Cursor::new(Vec::new());
        DynamicImage::ImageRgba8(img).write_to(&mut buf, ImageFormat::Png).unwrap();
        buf.into_inner()
    }

    #[test]
    fn kinds() {
        assert!(kind("profile").is_some() && kind("nope").is_none());
        assert!(kind("logo").unwrap().png && kind("logo").unwrap().column == Some(Column::Logo));
    }

    #[test]
    fn profile_is_downscaled_flattened_jpeg() {
        let out = process(&png_bytes(3000, 1500, Rgba([255, 0, 0, 0])), &kind("profile").unwrap()).unwrap();
        assert_eq!(&out[0..2], &[0xFF, 0xD8]);
        let img = image::load_from_memory(&out).unwrap();
        assert_eq!(img.width(), 1024);
        assert_eq!(img.height(), 512);
        // fully transparent pixels become white
        let p = img.to_rgb8().get_pixel(10, 10).0;
        assert!(p.iter().all(|&c| c > 240));
    }

    #[test]
    fn small_images_are_not_enlarged_and_logo_stays_png() {
        let out = process(&png_bytes(40, 20, Rgba([0, 0, 255, 128])), &kind("logo").unwrap()).unwrap();
        assert_eq!(&out[0..4], &[0x89, b'P', b'N', b'G']);
        let img = image::load_from_memory(&out).unwrap();
        assert_eq!((img.width(), img.height()), (40, 20));
        assert_eq!(img.to_rgba8().get_pixel(0, 0).0[3], 128);
    }

    #[test]
    fn heif_brands_are_detected() {
        assert!(is_heif(b"\0\0\0\x18ftypheic\0\0\0\0"));
        assert!(is_heif(b"\0\0\0\x1cftypavif\0\0\0\0"));
        assert!(!is_heif(b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR"));
        assert!(!is_heif(b"short"));
    }

    #[cfg(not(feature = "heif"))]
    #[test]
    fn heif_is_rejected_without_the_feature() {
        assert!(process(b"\0\0\0\x18ftypheic\0\0\0\0", &kind("profile").unwrap()).is_err());
    }

    #[test]
    fn garbage_is_rejected() {
        assert!(process(b"not an image", &kind("cover").unwrap()).is_err());
    }

    #[test]
    fn exif_orientation_is_read() {
        // SOI, APP1 "Exif" little-endian TIFF with one IFD0 entry (0x0112 = 6), EOI.
        let mut tiff = vec![b'I', b'I', 42, 0, 8, 0, 0, 0, 1, 0];
        tiff.extend_from_slice(&[0x12, 0x01, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0]);
        tiff.extend_from_slice(&[0, 0, 0, 0]);
        let mut seg = b"Exif\0\0".to_vec();
        seg.extend_from_slice(&tiff);
        let len = (seg.len() + 2) as u16;
        let mut jpeg = vec![0xFF, 0xD8, 0xFF, 0xE1];
        jpeg.extend_from_slice(&len.to_be_bytes());
        jpeg.extend_from_slice(&seg);
        jpeg.extend_from_slice(&[0xFF, 0xD9]);
        assert_eq!(jpeg_orientation(&jpeg), 6);
        assert_eq!(jpeg_orientation(b"nope"), 1);
    }
}
