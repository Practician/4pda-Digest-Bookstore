// Регрессионный тест дайджеста 21.12.26–27.12.26.
// Запуск: node tests/digest_regression.test.js
const fs = require('fs');
const path = require('path');
const assert = require('assert');

const html = fs.readFileSync(path.join(__dirname, '..', 'app/src/main/assets/4pda_digest_mobile.html'), 'utf8');

// --- Шаблон поста ---
assert(!html.includes('[center][/center]'), 'пустой [center][/center] остался');
assert(!html.includes('[spoiler=[b]'), 'вложенные теги в заголовке спойлера остались');
assert(html.includes('[spoiler=Новые книги добавленные в Книгохранилище]'));
assert(html.includes('[spoiler=Продолжения ранее опубликованных серий книг]'));

// --- Извлекаем NON_BOOK_TITLE + wrapArchiveSpoiler + parseDigestBlock из второго скрипта ---
const start = html.lastIndexOf('const NON_BOOK_TITLE');
const end = html.indexOf('function buildTree');
assert(start > 0 && end > start, 'не нашёл функции сборки');
const code = html.slice(start, end);
const mapGenre = (brown, indigo) => ({ brown, indigo });
const { parseDigestBlock, NON_BOOK_TITLE } = new Function('mapGenre', code + '\nreturn { parseDigestBlock, NON_BOOK_TITLE };')(mapGenre);

const opts = { capTwoGenres: false, dedupHeaders: false, cleanTalks: true };
function parse(text, isTalks = false) {
  return parseDigestBlock(text, isTalks, opts, new Set(), new Set());
}
const item = (id, title, ann) =>
  `[*][url="https://4pda.to/forum/index.php?showtopic=${id}"]${title}[/url] - ${ann}`;

// --- 15 поздравлений из реального дайджеста отсекаются ---
const greetings = [
  'С наступающим Новым Годом!',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — Новый 2027 год в Мультимедийных устройствах! Поздравление от Команды раздела.',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — Новый 2027 год в Квадрокоптеры! Поздравление от Команды раздела.',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — Украшаем елку 2026-27!',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — С наступающим 2027 годом! Итоги 2026 года и поздравление от команды раздела «Книжная лавка»',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — Новый 2027 год в Фото и Видео! Поздравление от Команды раздела.',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — Новый 2027 год в Носимых! Поздравление от Команды раздела.',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — Поздравления от команд профильных форумов:',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — С Новым годом! Поздравление от команды раздела Авто',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — Новогоднее поздравление с 2027 годом от раздела "Андроид - Первая Помощь"',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — С Новым 2027 годом! Поздравления от команды раздела Выбор и сравнение',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — Новогодние таланты 2027 на 4PDA. Фотоконкурс',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — Смешные картинки 2027',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — Чтобы настроение было праздничным, мы приготовили для вас конкурсы и игры.',
  'Поздравить с Новым годом жителей новостного ресурса можно будет здесь — ПРИЗЫ ДЛЯ УЧАСТНИКОВ ПРЕДОСТАВИЛИ РАЗРАБОТЧИКИ СЛЕДУЮЩЕГО ПО:',
];
greetings.forEach(g => assert(NON_BOOK_TITLE.test(g), 'не отсекается: ' + g));

// Настоящие книги не отсекаются
['Барико Валентин — Шпионаж в Средние века', 'Пехов Алексей — Посох Восьмого Круга. Ветер и искры 5',
 'Тесленок Кирилл — Цикл Проклятый магазин', 'Иган Грег — Субъективная космология 1-3']
  .forEach(g => assert(!NON_BOOK_TITLE.test(g), 'ложное срабатывание: ' + g));

// --- Счётчики: 11 новых / 52 продолжения после фильтрации ---
const goodNew = Array.from({ length: 11 }, (_, i) => item(2000 + i, `Автор ${i} — Книга ${i}`, 'Аннотация книги.'));
const newBlock = '[color=indigo][b]Фантастика[/b][/color][list]\n' +
  [...goodNew, item(1130816, greetings[0], 'Друзья, вот и подходит к концу 2026 год.')].join('\n') + '\n[/list]';
assert.strictEqual(parse(newBlock).length, 11, 'новых должно быть 11');

const goodCont = Array.from({ length: 52 }, (_, i) => item(3000 + i, `Автор ${i} — Серия ${i + 2}`, 'Аннотация продолжения.'));
const contBlock = '[color=indigo][b]Фантастика[/b][/color][list]\n' +
  [...goodCont, ...greetings.slice(1).map((g, i) => item(4000 + i, g, 'Поздравление.'))].join('\n') + '\n[/list]';
assert.strictEqual(parse(contBlock).length, 52, 'продолжений должно быть 52');

// --- Спойлер архива по перечислению ---
function one(title, ann) {
  const r = parse('[color=indigo][b]Фантастика[/b][/color][list]\n' + item(9999, title, ann) + '\n[/list]');
  assert.strictEqual(r.length, 1);
  return r[0].item;
}
const withSpoiler = [
  ['Свадковский Алексей — Стальной рыцарь 4-5', '4. Китай падает в пучину анархии. 5. Приключения воспитанников продолжаются.'],
  ['Вран Карина — Made in China 7, 10', '7-Глоссарий к Вороне. Здесь будет глоссарий. 10-Ворона мрачнее тучи. Деньги решают всё?'],
  ['Орлов Алекс — Механик 8-9', '[b]8. Механик-8. Радиопатрон[/b] Капитан Браун сошел с дистанции. [b]9. Механик-9. Обратная тяга[/b] Джек Ривер продолжает удивлять.'],
  ['Прядеев Евгений — Агентство "Светлый путь" 2-3', '[b]2. Охотники за потусторонним[/b] Ну и пусть по земле бродят оборотни. [b]3. Светлое зло[/b] Приключения продолжаются.'],
  ['Искатель Максим — Связист 1-2', '[b] 1. Ещё вчера я настраивал антенну. Теперь за немецкие позиции уходят танки. 2. Ржев. Декабрь 1942-го. Наступление захлёбывается.'],
  ['Иган Грег — Субъективная космология 1-3', '[b]1. Карантин[/b] Чудовищная сфера окружила Землю. [b]2. Город Перестановок[/b] В 2045 году бессмертие стало реальностью. [b]3. Отчаяние[/b] Недалекое будущее, 2055 год.'],
  ['Масляев Валерий — Коломбина 1-3', '[b]1. Зовите меня Коломбина[/b] Артефакты древних цивилизаций стоят дорого. [b]2. Зовите меня Коломбина. Книга 2[/b] Вторая часть приключений. [b]3. Зовите меня Коломбина. Книга 3[/b] Третья часть приключений.'],
];
for (const [title, ann] of withSpoiler) {
  const out = one(title, ann);
  assert(out.includes('[spoiler=Содержимое архива]'), 'нет спойлера: ' + title + '\n' + out);
  assert.strictEqual((out.match(/\[b\]/g) || []).length, (out.match(/\[\/b\]/g) || []).length, 'незакрытый [b]: ' + title);
}
// Без перечисления — без спойлера
const shmakov = one('Шмаков Алексей — Девятый 3-4', 'Я должен был умереть, когда напал на ублюдка. Я — Девятый. И я уничтожу всех.');
assert(!shmakov.includes('[spoiler='), 'Шмаков не должен получать спойлер: ' + shmakov);
const single = one('Пехов Алексей — Посох Восьмого Круга. Ветер и искры 5', 'Некромант Гафур после многих лет возвращается в Сахаль-Нефул.');
assert(!single.includes('[spoiler='), 'одиночная книга не должна получать спойлер');

console.log('OK: поздравления отсекаются (15), счётчики 11/52, спойлер архива по перечислению (7 есть, 2 нет), шаблон чистый');

// --- Аудит 28.12: ложные срабатывания фильтра ---
const { isNonBookTitle } = new Function('mapGenre', code + '\nreturn { isNonBookTitle };')(mapGenre);
['Иванов Иван — Новогодняя сказка', 'Петрова Анна — Конкурс красоты',
 'Сидоров Сидор — С Новым годом, любимая!', 'Ким Кир — Конкурсантка']
  .forEach(g => assert(!isNonBookTitle(g), 'книга отсечена фильтром: ' + g));
['Викторина по фантастике', 'Объявление администрации', 'Голосование за лучшую книгу 2026',
 'Правила раздела', 'Розыгрыш призов', 'С Рождеством! Поздравление от команды раздела Авто']
  .forEach(g => assert(isNonBookTitle(g), 'мусор не отсекается: ' + g));

// --- Многострочная архивная запись переживает пересборку ---
const archivePost = '[color=brown][b]Фантастика[/b][/color]\n[color=indigo][b]Фантастика[/b][/color][list]\n' +
  '[*][url="https://4pda.to/forum/index.php?showtopic=777&st=20&p=999"]Орлов Алекс — Механик 8-9[/url] [spoiler=Содержимое архива]\n' +
  '[b]8.[/b] Первая часть аннотации.\n[b]9.[/b] Вторая часть аннотации.\n[/spoiler]\n[/list]';
const reparsed = parse(archivePost);
assert.strictEqual(reparsed.length, 1, 'архивная запись потерялась при пересборке');
assert(reparsed[0].item.includes('Первая часть') && reparsed[0].item.includes('Вторая часть'),
  'аннотации архива потерялись: ' + reparsed[0].item);
assert(reparsed[0].item.includes('showtopic=777"]'), 'ссылка не нормализована: ' + reparsed[0].item);
assert.strictEqual((reparsed[0].item.match(/\[spoiler=/g) || []).length, 1, 'двойной спойлер архива');

// --- Одинаковые названия разных тем не теряются ---
const sameTitle = '[color=indigo][b]Фантастика[/b][/color][list]\n' +
  item(111, 'Иванов Иван — Цикл', 'Первая тема.') + '\n' +
  item(222, 'Иванов Иван — Цикл', 'Вторая тема, другое издание.') + '\n[/list]';
assert.strictEqual(parse(sameTitle).length, 2, 'одинаковые названия разных тем потеряны');

// --- splitTitle / annToBBCode / cleanForExport из первого скрипта ---
function extractFn(name) {
  const s = html.indexOf('function ' + name + '(');
  assert(s > 0, 'нет функции ' + name);
  let depth = 0;
  for (let i = html.indexOf('{', s); i < html.length; i++) {
    if (html[i] === '{') depth++;
    if (html[i] === '}' && --depth === 0) return html.slice(s, i + 1);
  }
  throw new Error('не закрылась ' + name);
}
const { splitTitle, annToBBCode, cleanForExport } = new Function(
  extractFn('splitTitle') + extractFn('cleanForExport') + extractFn('annToBBCode') +
  '\nreturn { splitTitle, annToBBCode, cleanForExport };')();
assert.strictEqual(splitTitle('Салтыков-Щедрин Михаил — Сказки').author, 'Салтыков-Щедрин Михаил');
assert.strictEqual(splitTitle('Иванов Иван, Петров Пётр, Сидоров Сидор — Цикл 2').volumes, '2');
assert.strictEqual(splitTitle('Никитин Александр — Встречный бой 1941').volumes, '');
assert.strictEqual(splitTitle('Вран Карина — Made in China 7, 10').volumes, '7, 10');
const cleaned = cleanForExport('Автор: Иванов\nФормат: FB2, EPUB\nАннотация: настоящий текст книги.\nСкачать: ссылка');
assert(cleaned.includes('настоящий текст'), 'cleanForExport потерял аннотацию после Формат: ' + cleaned);
const annBb = annToBBCode('[b]Жир[/b] текст [/list] [/spoiler] [spoiler=Скачать]мусор[/spoiler] конец');
assert(!annBb.includes('[/list]') && !annBb.includes('[spoiler'), 'чужие BB-теги в аннотации: ' + annBb);
assert.strictEqual((annBb.match(/\[b\]/g) || []).length, (annBb.match(/\[\/b\]/g) || []).length);
const longAnn = annToBBCode('Предложение про героя и его путь. '.repeat(80));
assert(longAnn.length <= 1300, 'длинная аннотация не обрезана: ' + longAnn.length);

console.log('OK2: фильтр без ложных срабатываний, архив пересобирается, дубли названий живут, splitTitle/аннотации чинятся');

// --- Ник текущего пользователя: только свой showuser=<member_id>, не первый на странице ---
const mainKt = fs.readFileSync(path.join(__dirname, '..',
  'app/src/main/java/com/bookparser/digest/MainActivity.kt'), 'utf8');
assert(!mainKt.includes('a[href*="showuser"]'), 'fallback на первую ссылку showuser вернулся');
assert(mainKt.includes('KEY_USERNAME_MEMBER_ID'), 'ник не привязан к member_id');
const jsStart = mainKt.indexOf('(function() {', mainKt.indexOf('Ник берём только'));
const jsEnd = mainKt.indexOf('})();', jsStart);
assert(jsStart > 0 && jsEnd > jsStart, 'не нашёл JS извлечения ника в MainActivity.kt');
const extractNickJs = mainKt.slice(jsStart, jsEnd + 5);
function extractNick(memberId, links, headerEl = null) {
  const document = {
    querySelectorAll: () => links.map(([href, text]) => ({
      getAttribute: n => (n === 'href' ? href : null), innerText: text, textContent: text,
    })),
    querySelector: () => headerEl,
  };
  const code = extractNickJs.replace('${jsQuote(memberId ?: "")}', JSON.stringify(memberId));
  return new Function('document', 'return ' + code)(document);
}
// Чужая ссылка первой, своя позже — берётся своя
assert.strictEqual(extractNick('12345', [
  ['index.php?showuser=999', 'Чужой Автор'],
  ['index.php?showuser=12345', 'Мой Ник'],
]), 'Мой Ник');
// Своей ссылки нет — пусто, а не чужое имя
assert.strictEqual(extractNick('12345', [['index.php?showuser=999', 'Чужой Автор']]), '');
// Похожий ID с лишней цифрой — не свой
assert.strictEqual(extractNick('12345', [['index.php?showuser=123456', 'Похожий']]), '');
// Без member_id чужие ссылки не берутся
assert.strictEqual(extractNick('', [['index.php?showuser=999', 'Чужой Автор']]), '');
// Шапка залогиненного как запасной надёжный источник
assert.strictEqual(extractNick('12345', [], {
  getAttribute: () => null, innerText: 'Ник Из Шапки', textContent: 'Ник Из Шапки',
}), 'Ник Из Шапки');
console.log('OK3: ник только по своему member_id, чужое имя не подхватывается');
