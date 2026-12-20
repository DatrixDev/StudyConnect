
const prepared = $('Build Points').first().json;
const SIZE = 64;
const items = [];
for (let i = 0; i < prepared.points.length; i += SIZE) items.push({ json: { points: prepared.points.slice(i, i + SIZE) } });
return items;
