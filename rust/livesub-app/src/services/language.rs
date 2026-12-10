/// Detect the script of OCR/CC text without audio transcription dependencies.
pub fn detect_script_language(text: &str) -> Option<&'static str> {
    let mut kana = 0; let mut hangul = 0; let mut thai = 0; let mut han = 0; let mut vi = 0;
    for c in text.chars() {
        match c {
            '\u{3040}'..='\u{30FF}' | '\u{31F0}'..='\u{31FF}' => kana += 1,
            '\u{AC00}'..='\u{D7AF}' | '\u{1100}'..='\u{11FF}' | '\u{3130}'..='\u{318F}' => hangul += 1,
            '\u{0E00}'..='\u{0E7F}' => thai += 1,
            '\u{4E00}'..='\u{9FFF}' | '\u{3400}'..='\u{4DBF}' => han += 1,
            c if "àáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđÀÁẢÃẠĂẰẮẲẴẶÂẦẤẨẪẬÈÉẺẼẸÊỀẾỂỄỆÌÍỈĨỊÒÓỎÕỌÔỒỐỔỖỘƠỜỚỞỠỢÙÚỦŨỤỪỨỬỮỰỲÝỶỸỴĐ".contains(c) => vi += 1,
            _ => {}
        }
    }
    if thai >= 2 { Some("th") } else if hangul >= 1 { Some("ko") } else if kana >= 1 { Some("ja") } else if han >= 1 { Some("zh") } else if vi >= 1 { Some("vi") } else { None }
}
