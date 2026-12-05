/* eslint-disable */
/**
 * Dữ liệu mẫu cho mock.
 *  - 2 bản ghi đầu: lấy NGUYÊN từ ví dụ trong swagger.yaml (dạng "example").
 *  - Các bản ghi còn lại: sinh tự động cho nhà máy Trax (Q5S002), xen kẽ
 *    dạng "example" và dạng "schema" để thử khả năng chuẩn hoá của backend.
 */

const FIRST = ['Jose', 'Serhat', 'Dharma', 'Harsh', 'Fabi', 'Minh', 'Lan', 'Tuan', 'Hoa', 'Khang', 'Linh', 'Bao', 'Vy', 'Nam', 'An'];
const TEAMS = ['MG Falcons', 'HCMC Tigers', 'Hanoi Dragons', 'Danang Waves', 'Saigon Stars', 'Hue Royals', 'Cantho Rivers'];
const ARTICLES = [
  ['HD6090', 'MTF22BW300'],
  ['HN7836', 'MTF23JS110'],
  ['IB4521', 'MTF24TP205'],
  ['JE1180', 'MTF25FB400'],
];
const SIZES = [
  ['XS 30-32', '32'],
  ['S 34-36', '36'],
  ['M 38-40', '40'],
  ['L 42-44', '44'],
  ['XL 46-48', '48'],
];
const COLORS = [
  ['mi_fw22_team_maroon', 'Team Maroon ADEY'],
  ['mi_fw22_team_navy', 'Team Navy Blue 0QA'],
  ['mi_fw22_black', 'Black 095A'],
  ['mi_fw22_white', 'White 001A'],
  ['mi_fw22_team_power_red', 'Team Power Red 6IK'],
];
const PRIORITIES = ['Normal', 'Normal', 'Normal', 'High', 'Urgent'];
const ORDER_TYPES_EXAMPLE = ['regular', 'regular', 'test', 'reorder'];
const ORDER_TYPES_SCHEMA = ['Regular', 'Regular', 'Test', 'Reorder'];

// PRNG cố định để dữ liệu ổn định giữa các lần chạy
function rng(seed) {
  let s = seed >>> 0;
  return () => {
    s = (s * 1664525 + 1013904223) >>> 0;
    return s / 4294967296;
  };
}

function imagesObject(base, recipe, views) {
  const o = {};
  for (const v of views) o[v] = `${base}/mock-images/${recipe}/${v}.svg`;
  return o;
}

function swaggerExamples(base) {
  const parts = [
    {
      name: 'jersey_team_crest_1',
      description: ['GRAPHIC_BACK'],
      location: 'top_back',
      application: 'sublimation',
      imageFile:
        'https://gtsprod-res.cloudinary.com/image/upload/e_trim/b_none/c_pad,w_512,h_512,g_center/c_mpad,w_512,h_512/v1718994391/embellishment-upload/szyu3kpqlrozxu4eewzu.ai',
      size: { height: '6.0 cm', width: '6.0 cm' },
      logocolors: ['black', 'white', 'team_maroon', 'team_onix'],
    },
    {
      name: 'jersey_base_part_10_30',
      description: ['Part 30', 'Part 10'],
      font: 'full_block',
      size: '15.2 cm',
      location: 'center_front',
      application: 'sublimation',
      text: '2',
      style: 'vertical',
      colorIdentifier: 'mi_fw22_team_maroon',
      colorDescription: 'Team Maroon ADEY',
      variant: 'graphic_color_one',
    },
  ];
  return [
    {
      __createdAt: '2025-06-16T03:10:00Z',
      customerOrderNumber: 'MIAD2CA556346',
      techDocNumber: 'MIAD2CA556346-529136',
      recipeId: '87238180',
      poNumber: '0901346766',
      customerPO: 'MG Falcons',
      orderType: 'regular',
      workingNumber: 'MTF22BW300',
      articleNumber: 'HD6090',
      totalQuantity: 5,
      orderDate: '2025-06-16',
      factoryCode: 'AZB014',
      priorityType: 'Normal',
      images: imagesObject(base, '87238180', ['Back', 'Front', 'Hero']),
      lineItems: [
        { quantity: 2, size: null, label: 'M 38-40', sourcing: 40 },
        { quantity: 2, size: null, label: 'S 34-36', sourcing: 36 },
        { quantity: 1, size: null, label: 'L 42-44', sourcing: 44 },
      ],
      parts,
    },
    {
      __createdAt: '2025-06-16T05:42:00Z',
      customerOrderNumber: 'MIAD2CA556346',
      techDocNumber: 'MIAD2CA556346-529136',
      recipeId: '87238188',
      poNumber: '0901346660',
      referencePONumber: '0901340000',
      customerPO: 'MG Falcons',
      orderType: 'regular',
      workingNumber: 'MTF22BW300',
      articleNumber: 'HD6090',
      totalQuantity: 5,
      orderDate: '2025-06-16',
      factoryCode: 'AZB014',
      priorityType: 'Normal',
      leagueRule: 'NCAA',
      images: imagesObject(base, '87238188', ['Back', 'Front', 'Hero', 'Left', 'Right']),
      lineItems: [
        {
          quantity: 2, size: null, label: 'M 38-40', sourcing: 40,
          rosters: [
            { playerInitials: 'JZ', playerName: 'Jose', playerNumber: 1 },
            { playerInitials: 'AS', playerName: 'Serhat', playerNumber: 22 },
          ],
        },
        {
          quantity: 2, size: null, label: 'S 34-36', sourcing: 36,
          rosters: [
            { playerInitials: 'DSR', playerName: 'Dharma', playerNumber: 11 },
            { playerInitials: 'SK', playerName: 'Harsh', playerNumber: 23 },
          ],
        },
        {
          quantity: 1, size: null, label: 'L 42-44', sourcing: 44,
          rosters: [{ playerInitials: 'FM', playerName: 'Fabi', playerNumber: 3 }],
        },
      ],
      parts,
    },
  ];
}

function generated(base, count) {
  const r = rng(20261118);
  const pick = (arr) => arr[Math.floor(r() * arr.length)];
  const out = [];
  const startMs = Date.parse('2026-09-01T00:00:00Z');

  for (let i = 0; i < count; i++) {
    const schemaShape = i % 2 === 1; // xen kẽ 2 dạng
    const recipe = String(87300000 + i * 37 + Math.floor(r() * 30));
    const po = '09014' + String(10000 + i * 113).padStart(5, '0');
    const [article, working] = pick(ARTICLES);
    const team = pick(TEAMS);
    const [colorId, colorDesc] = pick(COLORS);
    const created = new Date(startMs + i * 2.3 * 86400000 + Math.floor(r() * 36000000));
    const orderDate = created.toISOString().slice(0, 10);
    const orderNo = 'MIAD2VN' + String(600000 + i * 71);

    // line items + roster
    const sizeCount = 2 + Math.floor(r() * 3);
    const sizeStart = Math.floor(r() * (SIZES.length - sizeCount + 1));
    const lineItems = [];
    let total = 0;
    let num = 1 + Math.floor(r() * 5);
    for (let s = 0; s < sizeCount; s++) {
      const [label, sourcing] = SIZES[sizeStart + s];
      const qty = 1 + Math.floor(r() * 4);
      total += qty;
      const rosters = [];
      for (let q = 0; q < qty; q++) {
        const name = pick(FIRST);
        rosters.push({
          playerInitials: (name.slice(0, 1) + pick(FIRST).slice(0, 1)).toUpperCase(),
          playerName: name,
          playerNumber: schemaShape ? String(num) : num,
          ...(schemaShape ? { quantity: 1 } : {}),
        });
        num += 1 + Math.floor(r() * 6);
        if (num > 99) num = 1;
      }
      lineItems.push(
        schemaShape
          ? { quantity: qty, size: { label, sourcing }, rosters }
          : { quantity: qty, size: null, label, sourcing: Number(sourcing), rosters }
      );
    }

    const views = ['Front', 'Back', 'Hero', 'Left', 'Right'];
    const images = schemaShape
      ? views.map((v) => ({ [v]: `${base}/mock-images/${recipe}/${v}.svg` }))
      : imagesObject(base, recipe, views);

    const crest = schemaShape
      ? {
          name: 'jersey_team_crest_1',
          description: ['GRAPHIC_FRONT'],
          location: 'left_chest',
          application: 'heat_transfer',
          logoFile: `https://example.invalid/mock-artwork/${recipe}.ai`,
          height: '7.5 cm',
          width: '7.5 cm',
          logoColors: ['white', colorId.replace('mi_fw22_', '')],
        }
      : {
          name: 'jersey_team_crest_1',
          description: ['GRAPHIC_BACK'],
          location: 'top_back',
          application: 'sublimation',
          imageFile: `https://example.invalid/mock-artwork/${recipe}.ai`,
          size: { height: '6.0 cm', width: '6.0 cm' },
          logocolors: ['black', 'white', colorId.replace('mi_fw22_', '')],
        };

    const parts = [
      crest,
      {
        name: 'jersey_back_number',
        description: ['Part 30', 'Part 10'],
        font: pick(['full_block', 'college', 'team_sans']),
        size: schemaShape ? { width: '20.0 cm', height: '25.4 cm' } : '25.4 cm',
        location: 'center_back',
        application: 'sublimation',
        text: '10',
        style: 'vertical',
        colorIdentifier: colorId,
        colorDescription: colorDesc,
        textColorIdentifier: 'mi_fw22_white',
        textColorDescription: 'White 001A',
        variant: 'graphic_color_one',
      },
      {
        name: 'jersey_player_name',
        description: ['Part 40'],
        font: 'full_block',
        size: '7.6 cm',
        location: 'top_back',
        application: 'sublimation',
        text: 'NAME',
        style: 'arched',
        colorIdentifier: 'mi_fw22_white',
        colorDescription: 'White 001A',
        strokeColorIdentifier: colorId,
        strokeColorDescription: colorDesc,
      },
      {
        name: 'adidas_logo',
        type: 'logo_regular_80030003_right',
        location: 'right_chest',
        application: 'heat_transfer',
        colorIdentifier: 'mi_fw22_white',
        colorDescription: 'White 001A',
      },
    ];

    const rec = {
      __createdAt: created.toISOString(),
      ...(i === 5 ? { __conflict: true } : {}),
      customerOrderNumber: orderNo,
      techDocNumber: `${orderNo}-${530000 + i * 17}`,
      recipeId: recipe,
      poNumber: po,
      ...(i % 4 === 3 ? { referencePONumber: '09014' + String(10000 + (i - 3) * 113).padStart(5, '0') } : {}),
      customerPO: team,
      orderType: schemaShape ? pick(ORDER_TYPES_SCHEMA) : pick(ORDER_TYPES_EXAMPLE),
      workingNumber: working,
      articleNumber: article,
      totalQuantity: total,
      orderDate,
      factoryCode: 'Q5S002',
      priorityType: pick(PRIORITIES),
      ...(r() < 0.3 ? { leagueRule: pick(['NCAA', 'NFHS', 'V-League']) } : {}),
      images,
      lineItems,
      parts,
    };

    if (schemaShape) {
      Object.assign(rec, {
        destination: pick(['US', 'CA', 'VN', 'DE']),
        retailerName: pick(['Best Retailer', 'Team Sports Co', 'adidas Outlet']),
        customerName: team.split(' ').slice(1).join(' ') || team,
        techDocCreatedAt: created.toISOString(),
        shippingAddress: {
          firstName: 'adidas Outlet Store',
          address1: `${100 + i} Nguyen Van Linh`,
          address2: '',
          city: 'Ho Chi Minh City',
          state: null,
          postalCode: '700000',
          country: 'VN',
          telephone: '+84 28 0000 0000',
        },
      });
    }
    out.push(rec);
  }
  // mới nhất lên đầu
  return out.reverse();
}

function buildDataset(base) {
  return [...generated(base, 34), ...swaggerExamples(base)];
}

module.exports = { buildDataset };
