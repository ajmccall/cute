import { readFileSync } from 'node:fs';

// The checked-in contract is also the source for the service's response serializers.
const document = JSON.parse(readFileSync(new URL('../contract/openapi.json', import.meta.url), 'utf8')) as {components:{schemas:Record<string, unknown>}};
function expand(value:unknown):unknown {
  if (Array.isArray(value)) return value.map(expand);
  if (value && typeof value === 'object') {
    const object=value as Record<string,unknown>;
    if(typeof object.$ref==='string') {
      const name=object.$ref.replace('#/components/schemas/','');
      if(!document.components.schemas[name]) throw new Error('Unknown contract schema');
      return expand(document.components.schemas[name]);
    }
    return Object.fromEntries(Object.entries(object).map(([key,item])=>[key,expand(item)]));
  }
  return value;
}
const schema=(name:string)=>expand(document.components.schemas[name]) as Record<string,unknown>;
const error=schema('Error');
export const responses=(success:string)=>({200:schema(success),400:error,401:error,403:error,409:error,410:error,422:error,429:error});
export const params={type:'object',additionalProperties:false,required:['id'],properties:{id:{type:'string'}}};
